#!/usr/bin/env python3
"""Energy pipe resistance table, exact FE rounding and cross-target wiring."""
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import json

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java

BASE = ROOT / 'source-shared/src/main/java/buildcraft'
PROBE = r"""
import buildcraft.lib.logic.energy.PipeEnergyLoss;
import buildcraft.lib.logic.energy.EnergyMath;
import buildcraft.api.v2.pipe.PowerFlowSettings;
import buildcraft.api.v2.pipe.PipeMedium;
import java.math.BigInteger;
import java.util.Random;

public class EnergyPipeLossProbe {
    static long checks;
    static final int S = PipeEnergyLoss.SCALE;
    static void eq(long a, long b, String msg) {
        checks++;
        if (a != b) throw new AssertionError(msg + ": " + a + " != " + b);
    }
    static void ok(boolean b, String msg) { eq(b ? 1 : 0, 1, msg); }
    public static void main(String[] args) {
        String[] materials = {"cobblestone", "stone", "wood", "sandstone", "quartz", "iron", "gold", "diamond", "diamond_wood"};
        int[] rates = {20000, 10000, 5000, 10000, 5000, 5000, 2500, 1000, 1000};
        for (int i = 0; i < rates.length; i++) {
            int r = rates[i];
            eq(PipeEnergyLoss.resistancePpm(materials[i] + "_power"), r, "MJ material");
            eq(PipeEnergyLoss.resistancePpm(materials[i] + "_fe"), r, "FE material");
            eq(EnergyMath.applyResistance(S, r, S), S-r, "MJ one hop");
            long input = EnergyMath.inputForDelivered(10000L*S, Long.MAX_VALUE, r, S);
            ok(EnergyMath.applyResistance(input, r, S) >= 10000L*S, "MJ compensated demand");
            eq(PipeEnergyLoss.delivered(1000, 0, 999999), 1000, "disabled FE loss");
            eq(PipeEnergyLoss.remainderAfter(1000, 0, 999999), 999999, "disabled FE remainder unchanged");
            eq(EnergyMath.applyResistance(S, 0, S), S, "disabled MJ loss");
            // Every one-unit transmission is accounted for, including those entirely dissipated.
            int rem = 0, net = 0;
            for (int n=0; n<10000; n++) {
                net += PipeEnergyLoss.delivered(1, r, rem);
                rem = PipeEnergyLoss.remainderAfter(1, r, rem);
            }
            eq(net, 10000L - 10000L*r/S, "small FE transfers obey percentage");
            eq(rem, 10000L*r%S, "fractional remainder");
            // Random sizes, split packets and partial receiver acceptance; no energy is invented.
            Random random = new Random(i);
            long debited=0, received=0; rem=0;
            for (int n=0; n<10000; n++) {
                int gross=1+random.nextInt(50000), possible=PipeEnergyLoss.delivered(gross,r,rem);
                int accepted=random.nextInt(possible+1);
                int used = accepted>0 && accepted==possible ? gross : PipeEnergyLoss.inputForDelivered(accepted,gross,r,rem);
                eq(PipeEnergyLoss.delivered(used,r,rem), accepted, "partial acceptance");
                ok(used<=gross && used>=accepted, "source debit bounds");
                rem=PipeEnergyLoss.remainderAfter(used,r,rem);
                debited+=used; received+=accepted;
                eq(debited-received, debited*r/S, "total FE conservation");
                eq(rem, debited*r%S, "FE remainder conservation");
                int demand=1+random.nextInt(50000);
                int requested=PipeEnergyLoss.grossDemand(demand,Integer.MAX_VALUE,r);
                ok(PipeEnergyLoss.delivered(requested,r,999999)>=demand,"compensated FE demand");
            }
        }
        eq(PipeEnergyLoss.sanitizeRemainder(-1),0,"corrupt remainder lower bound");
        eq(PipeEnergyLoss.sanitizeRemainder(Integer.MAX_VALUE),S-1,"corrupt remainder upper bound");
        eq(PipeEnergyLoss.grossDemand(Integer.MAX_VALUE,Integer.MAX_VALUE,20000),Integer.MAX_VALUE,"FE saturation");
        eq(PipeEnergyLoss.delivered(Integer.MAX_VALUE, 20000, 999999), Integer.MAX_VALUE - ((long)Integer.MAX_VALUE*20000+999999)/S,"FE no overflow");
        // Exercise the long fast path and BigInteger fallback at the exact boundary.
        for (long amount : new long[]{1, 100, 256000000, Long.MAX_VALUE/S, Long.MAX_VALUE/S+1, Long.MAX_VALUE}) {
            for (int r : rates) {
                long expected = BigInteger.valueOf(amount).multiply(BigInteger.valueOf(S-r)).divide(BigInteger.valueOf(S)).longValueExact();
                eq(EnergyMath.applyResistance(amount,r,S),Math.max(1,expected),"MJ overflow-safe retention");
                BigInteger wanted=BigInteger.valueOf(amount).multiply(BigInteger.valueOf(S)).add(BigInteger.valueOf(S-r-1)).divide(BigInteger.valueOf(S-r));
                eq(EnergyMath.inputForDelivered(amount,Long.MAX_VALUE,r,S),wanted.min(BigInteger.valueOf(Long.MAX_VALUE)).longValueExact(),"MJ overflow-safe gross request");
            }
        }
        eq(new PowerFlowSettings(PipeMedium.EXTERNAL_ENERGY, 160, 0, 5000, true, false).resistancePpm(),5000,"FE API settings");
        eq(new PowerFlowSettings(PipeMedium.EXTERNAL_ENERGY, 160, -1, -1, true, false).resistancePpm(),-1,"legacy FE API settings");
        System.out.println("Energy pipe loss arithmetic: " + checks + " assertions passed");
    }
}
"""

class EnergyPipeLossTest(unittest.TestCase):
    def test_java_arithmetic(self):
        with tempfile.TemporaryDirectory() as td:
            probe=Path(td)/'EnergyPipeLossProbe.java'; probe.write_text(PROBE)
            sources=[BASE/'lib/logic/energy'/name for name in ('PipeEnergyLoss.java','EnergyMath.java')]
            sources += [BASE/'api/v2/pipe'/name for name in ('PipeMedium.java','PowerFlowSettings.java')]
            subprocess.run(['javac','--release','17','-d',td,*map(str,sources),str(probe)],check=True)
            subprocess.run(['java','-cp',td,'EnergyPipeLossProbe'],check=True)

    def test_client_tooltip_sync(self):
        # Compile and exercise the real packet handler with minimal loader/network stubs.
        stubs = {
            'buildcraft/transport/BCTransportConfig.java': '''package buildcraft.transport;
                public class BCTransportConfig {
                    public static boolean energyLossEnabled;
                    private static boolean client;
                    public static boolean showEnergyLossTooltip(){return client;}
                    public static void setClientEnergyLossEnabled(boolean enabled){client=enabled;}
                }''',
            'buildcraft/lib/misc/MessageUtil.java': '''package buildcraft.lib.misc;
                public class MessageUtil {
                    public static Runnable pending;
                    public static void doDelayedServer(int delay,Runnable task){pending=task;}
                    public static void flush(){Runnable task=pending;pending=null;if(task!=null)task.run();}
                }''',
            'buildcraft/lib/net/BCPacketContext.java': '''package buildcraft.lib.net;
                public interface BCPacketContext {
                    BCNetworkSide side(); void enqueueWork(Runnable task); void setPacketHandled(boolean value);
                }''',
            'buildcraft/lib/net/MessageManager.java': '''package buildcraft.lib.net;
                import buildcraft.transport.net.MessagePipeEnergyLossSettings;
                import net.minecraft.server.level.ServerPlayer;
                public class MessageManager {
                    public static MessagePipeEnergyLossSettings sent;
                    public static int count;
                    public static void sendTo(Object msg,ServerPlayer player){sent=(MessagePipeEnergyLossSettings)msg;count++;}
                }''',
            'buildcraft/lib/net/NetworkSecurity.java': '''package buildcraft.lib.net;
                import net.minecraft.network.FriendlyByteBuf;
                public class NetworkSecurity {
                    public static void requireFullyRead(FriendlyByteBuf b,String name){if(b.readableBytes()!=0)throw new IllegalArgumentException(name);}
                }''',
            'buildcraft/lib/platform/events/PlatformEvents.java': '''package buildcraft.lib.platform.events;
                import java.util.function.Consumer;
                public class PlatformEvents {
                    public record Join(Object getEntity) {}
                    public static Consumer<Join> join;
                    public static int count;
                    public static void entityJoin(Consumer<Join> handler){join=handler;count++;}
                    public static boolean isClient(){return true;}
                }''',
            'buildcraft/lib/platform/events/PlatformClientEvents.java': '''package buildcraft.lib.platform.events;
                public class PlatformClientEvents {
                    public static Runnable in,out;
                    public static void login(Runnable task){in=task;}
                    public static void logout(Runnable task){out=task;}
                }''',
            'net/minecraft/server/level/ServerPlayer.java': '''package net.minecraft.server.level;
                public class ServerPlayer {
                    public Object connection=new Object(); public boolean removed;
                    public boolean isRemoved(){return removed;}
                }''',
            'net/minecraft/network/FriendlyByteBuf.java': '''package net.minecraft.network;
                public class FriendlyByteBuf {
                    private final java.util.ArrayDeque<Boolean> values=new java.util.ArrayDeque<>();
                    public void writeBoolean(boolean v){values.add(v);}
                    public boolean readBoolean(){return values.remove();}
                    public int readableBytes(){return values.size();}
                }''',
            'TooltipSyncProbe.java': '''import buildcraft.transport.BCTransportConfig;
                import buildcraft.transport.net.MessagePipeEnergyLossSettings;
                import buildcraft.lib.net.*;
                import buildcraft.lib.misc.MessageUtil;
                import buildcraft.lib.platform.events.*;
                import net.minecraft.network.FriendlyByteBuf;
                import net.minecraft.server.level.ServerPlayer;
                public class TooltipSyncProbe {
                    static int checks;
                    static void ok(boolean b){checks++;if(!b)throw new AssertionError("check "+checks);}
                    static class Context implements BCPacketContext {
                        final BCNetworkSide side; boolean handled; Runnable work;
                        Context(BCNetworkSide s){side=s;}
                        public BCNetworkSide side(){return side;}
                        public void enqueueWork(Runnable r){work=r;}
                        public void setPacketHandled(boolean v){handled=v;}
                    }
                    static void receive(boolean enabled){
                        Context ctx=new Context(BCNetworkSide.CLIENT);
                        MessagePipeEnergyLossSettings.HANDLER.accept(new MessagePipeEnergyLossSettings(enabled),()->ctx);
                        ok(ctx.handled && ctx.work!=null);ctx.work.run();
                    }
                    public static void main(String[] args){
                        ok(!BCTransportConfig.showEnergyLossTooltip());
                        MessagePipeEnergyLossSettings.registerGameplayEvents();
                        MessagePipeEnergyLossSettings.registerGameplayEvents();ok(PlatformEvents.count==1);
                        for(boolean enabled:new boolean[]{false,true}){
                            var b=new FriendlyByteBuf();
                            MessagePipeEnergyLossSettings.toBytes(new MessagePipeEnergyLossSettings(enabled),b);
                            ok(b.readableBytes()==1);ok(new MessagePipeEnergyLossSettings(b).enabled()==enabled);
                        }
                        var extra=new FriendlyByteBuf();extra.writeBoolean(true);extra.writeBoolean(false);
                        try{new MessagePipeEnergyLossSettings(extra);throw new AssertionError("trailing byte accepted");}
                        catch(IllegalArgumentException expected){checks++;}
                        var player=new ServerPlayer();
                        PlatformEvents.join.accept(new PlatformEvents.Join(player));ok(MessageManager.count==0);
                        BCTransportConfig.energyLossEnabled=true;MessageUtil.flush();
                        ok(MessageManager.count==1 && MessageManager.sent.enabled());
                        ok(!BCTransportConfig.showEnergyLossTooltip());
                        receive(true);ok(BCTransportConfig.showEnergyLossTooltip());
                        PlatformClientEvents.out.run();ok(!BCTransportConfig.showEnergyLossTooltip());
                        receive(true);PlatformClientEvents.in.run();ok(!BCTransportConfig.showEnergyLossTooltip());
                        receive(true);receive(false);ok(!BCTransportConfig.showEnergyLossTooltip());
                        ok(BCTransportConfig.energyLossEnabled);
                        Context forged=new Context(BCNetworkSide.SERVER);
                        MessagePipeEnergyLossSettings.HANDLER.accept(new MessagePipeEnergyLossSettings(false),()->forged);
                        ok(!forged.handled && forged.work==null && BCTransportConfig.energyLossEnabled);
                        BCTransportConfig.energyLossEnabled=false;
                        PlatformEvents.join.accept(new PlatformEvents.Join(player));MessageUtil.flush();
                        ok(MessageManager.count==2 && !MessageManager.sent.enabled());
                        player.removed=true;PlatformEvents.join.accept(new PlatformEvents.Join(player));MessageUtil.flush();ok(MessageManager.count==2);
                        player.removed=false;player.connection=null;PlatformEvents.join.accept(new PlatformEvents.Join(player));MessageUtil.flush();ok(MessageManager.count==2);
                        System.out.println("Tooltip settings sync: "+checks+" assertions passed");
                    }
                }''',
        }
        with tempfile.TemporaryDirectory() as td:
            work = Path(td)
            sources = [BASE/'transport/net/MessagePipeEnergyLossSettings.java', BASE/'lib/net/BCNetworkSide.java']
            for name, code in stubs.items():
                file = work/name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(code, encoding='utf-8')
                sources.append(file)
            subprocess.run(['javac','--release','17','-d',td,*map(str,sources)],check=True,timeout=30)
            subprocess.run(['java','-cp',td,'TooltipSyncProbe'],check=True,timeout=15)

    def test_all_target_wiring(self):
        for target in target_ids():
            with self.subTest(target=target):
                def read(rel): return read_materialized_java(target, 'src/main/java/buildcraft/'+rel)
                cfg=read('transport/BCTransportConfig.java')
                self.assertIn('.define("pipes.energyLossEnabled", false)',cfg)
                self.assertIn('public static boolean energyLossEnabled = false;',cfg)
                self.assertIn('energyLossEnabled = propEnergyLossEnabled.get()',cfg)
                for name, demand, loss in [('PipeFlowPower','transferQueryTemp','EnergyMath.applyResistance(input, effectiveResistance()'),('PipeFlowForgeEnergy','transferQuery','PipeEnergyLoss.delivered(offered, resistance, lossRemainder)')]:
                    flow=read('transport/pipe/flow/'+name+'.java')
                    self.assertIn('BCTransportConfig.energyLossEnabled ?',flow)
                    self.assertIn(demand+'[face.ordinal()] = grossForLoss(query)',flow)
                    self.assertIn(loss,flow)
                    if name=='PipeFlowForgeEnergy':
                        self.assertIn('nbt.putInt("lossRemainder", lossRemainder)',flow)
                        self.assertIn('lossRemainder = PipeEnergyLoss.sanitizeRemainder(',flow)
                        self.assertIn('lossRemainder = PipeEnergyLoss.remainderAfter(used, resistance, lossRemainder)',flow)
                item=read('transport/item/ItemPipeHolder.java')
                self.assertEqual(item.count('"tip.pipe.energy_loss"'),2)
                self.assertEqual(item.count('if (BCTransportConfig.showEnergyLossTooltip())'),2)
                bootstrap=read('transport/BCTransport.java')
                self.assertIn('MessagePipeEnergyLossSettings.HANDLER', bootstrap)
                self.assertIn('MessagePipeEnergyLossSettings.registerGameplayEvents()', bootstrap)
                sync=read('transport/net/MessagePipeEnergyLossSettings.java')
                self.assertIn('context.side() != BCNetworkSide.CLIENT', sync)
                self.assertIn('new MessagePipeEnergyLossSettings(BCTransportConfig.energyLossEnabled)', sync)
                self.assertIn('PlatformClientEvents.login(ClientSession::reset)', sync)
                self.assertIn('PlatformClientEvents.logout(ClientSession::reset)', sync)
                self.assertIn('PipeApi.getPowerTransferInfo(definition).resistancePerTick',item)
                self.assertIn('PipeApi.getForgeEnergyTransferInfo(definition).resistancePpm',item)
        lang=json.loads((ROOT/'source-shared/src/main/resources/assets/buildcraft/lang/en_us.json').read_text())
        self.assertEqual(lang['tip.pipe.energy_loss'], 'Energy loss: %s%% per pipe')

if __name__ == '__main__':
    unittest.main(verbosity=2)
