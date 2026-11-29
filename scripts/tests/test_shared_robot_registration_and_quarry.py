#!/usr/bin/env python3
"""Compile shared gameplay helpers with small API doubles, not Minecraft runtime substitutes."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

from scripts.tests.shared_source_fixture import read_materialized_java
from scripts.source_config import load_properties, target_ids

PRODUCTION = (
    'buildcraft/robotics/RobotAiRegistration.java',
    'buildcraft/robotics/RobotStationInventory.java',
    'buildcraft/robotics/ai/RobotFluidUnloading.java',
    'buildcraft/robotics/statements/RobotGateItemFilter.java',
    'buildcraft/builders/tile/QuarryFluidBlocks.java',
)

# Pinned pre-refactor serialization order. A dash means no explicit legacy class alias.
REGISTRATIONS = '''
AIRobotMain main buildcraft.robotics.ai.AIRobotMain
BoardRobotPicker boardPicker buildcraft.robotics.boards.BoardRobotPicker
BoardRobotCarrier boardCarrier buildcraft.robotics.boards.BoardRobotCarrier
BoardRobotFluidCarrier boardFluidCarrier buildcraft.robotics.boards.BoardRobotFluidCarrier
BoardRobotLumberjack boardLumberjack buildcraft.robotics.boards.BoardRobotLumberjack
BoardRobotHarvester boardHarvester buildcraft.robotics.boards.BoardRobotHarvester
BoardRobotMiner boardMiner buildcraft.robotics.boards.BoardRobotMiner
BoardRobotPlanter boardPlanter buildcraft.robotics.boards.BoardRobotPlanter
BoardRobotFarmer boardFarmer buildcraft.robotics.boards.BoardRobotFarmer
BoardRobotLeaveCutter boardLeaveCutter buildcraft.robotics.boards.BoardRobotLeaveCutter
BoardRobotButcher boardButcher buildcraft.robotics.boards.BoardRobotButcher
BoardRobotShepherd boardShepherd -
BoardRobotFisher boardFisher -
BoardRobotBeekeeper boardBeekeeper -
BoardRobotShovelman boardShovelman buildcraft.robotics.boards.BoardRobotShovelman
BoardRobotPump boardPump buildcraft.robotics.boards.BoardRobotPump
BoardRobotDelivery boardRobotDelivery buildcraft.robotics.boards.BoardRobotDelivery
BoardRobotKnight boardKnight buildcraft.robotics.boards.BoardRobotKnight
BoardRobotBomber boardBomber buildcraft.robotics.boards.BoardRobotBomber
BoardRobotStripes boardStripes buildcraft.robotics.boards.BoardRobotStripes
BoardRobotBuilder boardBuilder buildcraft.robotics.boards.BoardRobotBuilder
AIRobotFetchItem fetchItem buildcraft.robotics.ai.AIRobotFetchItem
AIRobotFetchAndEquipItemStack fetchAndEquipItemStack buildcraft.robotics.ai.AIRobotFetchAndEquipItemStack
AIRobotSearchBlock searchBlock buildcraft.robotics.ai.AIRobotSearchBlock
AIRobotSearchRandomGroundBlock searchRandomGroundBlock buildcraft.robotics.ai.AIRobotSearchRandomGroundBlock
AIRobotSearchEntity searchEntity buildcraft.robotics.ai.AIRobotSearchEntity
AIRobotSearchAndGotoBlock searchAndGotoBlock buildcraft.robotics.ai.AIRobotSearchAndGotoBlock
AIRobotBreak break buildcraft.robotics.ai.AIRobotBreak
AIRobotPumpBlock pumpBlock buildcraft.robotics.ai.AIRobotPumpBlock
AIRobotAttack attack buildcraft.robotics.ai.AIRobotAttack
AIRobotShearSheep shearSheep -
AIRobotFish fish -
AIRobotHarvestBeehive harvestBeehive -
AIRobotHarvest harvest buildcraft.robotics.ai.AIRobotHarvest
AIRobotPlant plant buildcraft.robotics.ai.AIRobotPlant
AIRobotUseToolOnBlock useToolOnBlock buildcraft.robotics.ai.AIRobotUseToolOnBlock
AIRobotStripesHandler stripesHandler buildcraft.robotics.ai.AIRobotStripesHandler
AIRobotGotoBlock gotoBlock buildcraft.robotics.ai.AIRobotGotoBlock
AIRobotStraightMoveTo straightMoveTo buildcraft.robotics.ai.AIRobotStraightMoveTo
AIRobotGotoStation gotoStation buildcraft.robotics.ai.AIRobotGotoStation
AIRobotGoAndLinkToDock goAndLinkToDock buildcraft.robotics.ai.AIRobotGoAndLinkToDock
AIRobotGotoStationToLoad gotoStationToLoad buildcraft.robotics.ai.AIRobotGotoStationToLoad
AIRobotGotoStationAndLoad gotoStationAndLoad buildcraft.robotics.ai.AIRobotGotoStationAndLoad
AIRobotGotoStationToLoadFluids gotoStationToLoadFluids buildcraft.robotics.ai.AIRobotGotoStationToLoadFluids
AIRobotGotoStationAndLoadFluids gotoStationAndLoadFluids buildcraft.robotics.ai.AIRobotGotoStationAndLoadFluids
AIRobotGotoStationToUnload gotoStationToUnload buildcraft.robotics.ai.AIRobotGotoStationToUnload
AIRobotGotoStationAndUnload gotoStationAndUnload buildcraft.robotics.ai.AIRobotGotoStationAndUnload
AIRobotGotoStationToUnloadFluids gotoStationToUnloadFluids buildcraft.robotics.ai.AIRobotGotoStationToUnloadFluids
AIRobotGotoStationAndUnloadFluids gotoStationAndUnloadFluids buildcraft.robotics.ai.AIRobotGotoStationAndUnloadFluids
AIRobotSearchStackRequest searchStackRequest buildcraft.robotics.ai.AIRobotSearchStackRequest
AIRobotSearchStation searchStation buildcraft.robotics.ai.AIRobotSearchStation
AIRobotSearchAndGotoStation searchAndGotoStation buildcraft.robotics.ai.AIRobotSearchAndGotoStation
AIRobotLoad load buildcraft.robotics.ai.AIRobotLoad
AIRobotLoadFluids loadFluids buildcraft.robotics.ai.AIRobotLoadFluids
AIRobotDeliverRequested deliverRequested buildcraft.robotics.ai.AIRobotDeliverRequested
AIRobotUnload unload buildcraft.robotics.ai.AIRobotUnload
AIRobotUnloadFluids unloadFluids buildcraft.robotics.ai.AIRobotUnloadFluids
AIRobotGotoSleep gotoSleep buildcraft.robotics.ai.AIRobotGotoSleep
AIRobotSleep sleep buildcraft.robotics.ai.AIRobotSleep
AIRobotRecharge recharge buildcraft.robotics.ai.AIRobotRecharge
AIRobotReturnToLostStation returnToLostStation -
AIRobotShutdown shutdown buildcraft.robotics.ai.AIRobotShutdown
'''.strip().splitlines()

STUBS = {
    'buildcraft/robotics/internal/legacy/robots/RobotManager.java': '''package buildcraft.robotics.internal.legacy.robots;
import java.util.*;
public final class RobotManager {
    public static final List<String> entries=new ArrayList<>();
    private static final Map<Class<?>,String> names=new HashMap<>();
    public static String getAIRobotName(Class<?> type){return names.get(type);}
    public static void registerAIRobot(Class<?> type,String name){registerAIRobot(type,name,null);}
    public static void registerAIRobot(Class<?> type,String name,String alias){
        if(names.putIfAbsent(type,name)!=null)throw new AssertionError("duplicate registration");
        entries.add(type.getSimpleName()+" "+name+" "+(alias==null?"-":alias));
    }
    public static void clear(){entries.clear();names.clear();}
}''',
    'net/minecraft/world/Container.java': 'package net.minecraft.world; public interface Container {}',
    'net/minecraft/world/level/block/entity/BlockEntity.java': 'package net.minecraft.world.level.block.entity; public class BlockEntity {}',
    'buildcraft/lib/misc/BlockUtil.java': '''package buildcraft.lib.misc;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;
public class BlockUtil {
    public static Container combined; public static int calls;
    public static Container getCombinedDoubleChestContainer(BlockEntity block){calls++;return combined;}
}''',
    'net/minecraft/world/item/ItemStack.java': '''package net.minecraft.world.item;
public class ItemStack {
    public static final ItemStack EMPTY=new ItemStack("","",0);
    public static int tags,components;
    public final String item,data;public int count;
    public ItemStack(String item,String data,int count){this.item=item;this.data=data;this.count=count;}
    public boolean isEmpty(){return count<=0;}
    public ItemStack copy(){return new ItemStack(item,data,count);}
    public static boolean isSameItemSameTags(ItemStack a,ItemStack b){tags++;return a.item.equals(b.item)&&a.data.equals(b.data);}
    public static boolean isSameItemSameComponents(ItemStack a,ItemStack b){components++;return a.item.equals(b.item)&&a.data.equals(b.data);}
}''',
    'buildcraft/lib/internal/core/IStackFilter.java': '''package buildcraft.lib.internal.core;
import net.minecraft.world.item.ItemStack;
public interface IStackFilter {boolean matches(ItemStack stack);}''',
    'buildcraft/lib/internal/core/IFluidFilter.java': 'package buildcraft.lib.internal.core; public interface IFluidFilter {}',
    'buildcraft/lib/internal/statement/IStatement.java': 'package buildcraft.lib.internal.statement; public interface IStatement {}',
    'buildcraft/lib/internal/statement/IStatementParameter.java': '''package buildcraft.lib.internal.statement;
import net.minecraft.world.item.ItemStack;
public interface IStatementParameter {ItemStack getItemStack();}''',
    'buildcraft/lib/internal/statement/StatementSlot.java': '''package buildcraft.lib.internal.statement;
public class StatementSlot {
    public final IStatement statement; public final IStatementParameter[] parameters;
    public StatementSlot(IStatement statement,IStatementParameter[] parameters){this.statement=statement;this.parameters=parameters;}
}''',
    'buildcraft/robotics/internal/legacy/robots/DockingStation.java': '''package buildcraft.robotics.internal.legacy.robots;
import java.util.*;import buildcraft.lib.internal.statement.StatementSlot;
public class DockingStation {
    public final List<StatementSlot> actions=new ArrayList<>(); public Object output; public int outputCalls;
    public Iterable<StatementSlot> getActiveActions(){return actions;}
    public Object getFluidOutput(){outputCalls++;return output;}
}''',
    'buildcraft/robotics/statements/ActionRobotFilter.java': '''package buildcraft.robotics.statements;
import buildcraft.lib.internal.core.IFluidFilter;import buildcraft.lib.internal.statement.IStatement;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
public class ActionRobotFilter implements IStatement {
    public static boolean allowFluid;public static int fluidCalls;public static IFluidFilter lastFilter;public static Class<?> lastAction;
    public static boolean canInteractWithFluid(DockingStation station,IFluidFilter filter,Class<?> action){fluidCalls++;lastFilter=filter;lastAction=action;return allowFluid;}
}''',
    'buildcraft/robotics/statements/ActionStationAcceptFluids.java': '''package buildcraft.robotics.statements;
import buildcraft.lib.internal.statement.IStatement;
public class ActionStationAcceptFluids implements IStatement {}''',
    'buildcraft/lib/inventory/filter/PassThroughStackFilter.java': '''package buildcraft.lib.inventory.filter;
import buildcraft.lib.internal.core.IStackFilter;import net.minecraft.world.item.ItemStack;
public class PassThroughStackFilter implements IStackFilter{public boolean matches(ItemStack stack){return true;}}''',
    'buildcraft/lib/inventory/filter/ArrayStackOrListFilter.java': '''package buildcraft.lib.inventory.filter;
import buildcraft.lib.internal.core.IStackFilter;import net.minecraft.world.item.ItemStack;
public class ArrayStackOrListFilter implements IStackFilter{
    public final ItemStack[] stacks;public ArrayStackOrListFilter(ItemStack[] stacks){this.stacks=stacks;}
    public boolean matches(ItemStack stack){for(ItemStack allowed:stacks)if(allowed.item.equals(stack.item))return true;return false;}
}''',
    'net/minecraft/world/level/block/Block.java': 'package net.minecraft.world.level.block; public class Block {}',
    'net/minecraft/world/level/block/Blocks.java': '''package net.minecraft.world.level.block;
public class Blocks {public static final Block BUBBLE_COLUMN=new Block(),WATER=new Block(),STONE=new Block(),OIL=new Block();}''',
    'net/minecraft/world/level/material/Fluid.java': 'package net.minecraft.world.level.material; public class Fluid {}',
    'net/minecraft/world/level/material/Fluids.java': '''package net.minecraft.world.level.material;
public class Fluids{public static final Fluid EMPTY=new Fluid(),WATER=new Fluid();}''',
    'net/minecraft/world/level/block/state/BlockState.java': '''package net.minecraft.world.level.block.state;
import net.minecraft.world.level.block.Block;import net.minecraft.world.level.material.FluidState;
public class BlockState{
    private final Block block;private final FluidState fluid;
    public BlockState(Block block,FluidState fluid){this.block=block;this.fluid=fluid;}
    public Block getBlock(){return block;}public FluidState getFluidState(){return fluid;}public boolean is(Block other){return block==other;}
}''',
    'net/minecraft/world/level/material/FluidState.java': '''package net.minecraft.world.level.material;
import net.minecraft.world.level.block.Block;import net.minecraft.world.level.block.state.BlockState;
public class FluidState{
    private final Fluid fluid;private final Block legacy;
    public FluidState(Fluid fluid,Block legacy){this.fluid=fluid;this.legacy=legacy;}
    public boolean isEmpty(){return fluid==Fluids.EMPTY;}public Fluid getType(){return fluid;}
    public BlockState createLegacyBlock(){return new BlockState(legacy,this);}
}''',
    'buildcraft/robotics/RegistrationAndInventoryProbe.java': '''package buildcraft.robotics;
import java.util.*;import buildcraft.robotics.internal.legacy.robots.RobotManager;
import buildcraft.robotics.ai.AIRobotMain;import buildcraft.lib.misc.BlockUtil;
import net.minecraft.world.Container;import net.minecraft.world.level.block.entity.BlockEntity;
public class RegistrationAndInventoryProbe{
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    static class Chest extends BlockEntity implements Container {}
    public static void main(String[] args){
        RobotAiRegistration.registerRoboticsAI();
        check(RobotManager.entries.equals(Arrays.asList(args)),"registration order, classes, ids and aliases: "+RobotManager.entries);
        RobotAiRegistration.registerRoboticsAI();
        check(RobotManager.entries.equals(Arrays.asList(args)),"duplicate bootstrap guard");
        RobotManager.clear();RobotManager.registerAIRobot(AIRobotMain.class,"external");RobotAiRegistration.registerRoboticsAI();
        check(RobotManager.entries.size()==1,"existing main registration guard");
        check(RobotStationInventory.getNeighbourItemContainer(null)==null&&BlockUtil.calls==0,"missing neighbour");
        var half=new Chest();var combined=new Chest();BlockUtil.combined=combined;
        check(RobotStationInventory.getNeighbourItemContainer(half)==combined,"combined chest preferred");
        BlockUtil.combined=null;
        check(RobotStationInventory.getNeighbourItemContainer(half)==half,"ordinary container fallback");
        check(RobotStationInventory.getNeighbourItemContainer(new BlockEntity())==null,"non-container");
    }
}''',
    'buildcraft/robotics/ai/FluidUnloadingProbe.java': '''package buildcraft.robotics.ai;
import buildcraft.lib.internal.core.IFluidFilter;import buildcraft.lib.internal.statement.StatementSlot;
import buildcraft.robotics.internal.legacy.robots.DockingStation;import buildcraft.robotics.statements.*;
public class FluidUnloadingProbe{
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        var station=new DockingStation();var filter=new IFluidFilter(){};
        check(!RobotFluidUnloading.canUnloadFluid(station,filter,true)&&station.outputCalls==0,"explicit action required");
        check(!RobotFluidUnloading.canUnloadFluid(station,filter,false),"missing output");
        station.output=new Object();
        check(RobotFluidUnloading.canUnloadFluid(station,filter,false),"plain fluid pipe");
        station.actions.add(new StatementSlot(new ActionRobotFilter(),null));
        check(RobotFluidUnloading.canUnloadFluid(station,filter,false)&&ActionRobotFilter.fluidCalls==0,"unrelated action");
        station.actions.add(new StatementSlot(new ActionStationAcceptFluids(),null));int before=station.outputCalls;
        check(!RobotFluidUnloading.canUnloadFluid(station,filter,false)&&station.outputCalls==before,"explicit rejection wins over pipe");
        ActionRobotFilter.allowFluid=true;
        check(RobotFluidUnloading.canUnloadFluid(station,filter,true)&&ActionRobotFilter.lastFilter==filter&&ActionRobotFilter.lastAction==ActionStationAcceptFluids.class,"explicit filter and action forwarded");
    }
}''',
    'buildcraft/robotics/statements/ItemGateFilterProbe.java': '''package buildcraft.robotics.statements;
import buildcraft.lib.internal.statement.*;import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.lib.inventory.filter.*;import net.minecraft.world.item.ItemStack;
public class ItemGateFilterProbe{
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        var red=new ItemStack("wool","red",3);var blue=new ItemStack("wool","blue",7);
        IStatementParameter[] params={null,()->ItemStack.EMPTY,()->red};
        check(RobotGateItemFilter.matches(null,blue)&&RobotGateItemFilter.matches(new IStatementParameter[]{null,()->ItemStack.EMPTY},blue),"no active item filter");
        check(!RobotGateItemFilter.matches(params,blue)&&RobotGateItemFilter.matches(params,red.copy()),"exact item data equality");
        boolean modern=Boolean.parseBoolean(args[0]);
        check(modern?(ItemStack.tags==0&&ItemStack.components==2):(ItemStack.tags==2&&ItemStack.components==0),"native stack comparison selected");
        var station=new DockingStation();var action=new ActionRobotFilter();
        check(!RobotGateItemFilter.canInteractWithItem(null,null,ActionRobotFilter.class),"missing station");
        check(RobotGateItemFilter.getGateFilter(null) instanceof PassThroughStackFilter,"missing filter pass through");
        station.actions.add(new StatementSlot(new ActionStationAcceptFluids(),params));
        check(RobotGateItemFilter.getGateFilterStacks(station).isEmpty(),"unrelated gate action");
        station.actions.add(new StatementSlot(action,params));
        var found=RobotGateItemFilter.getGateFilterStacks(station);
        check(found.size()==1,"one nonempty filter");var stored=found.iterator().next();
        check(stored!=red&&stored.count==3&&stored.data.equals("red"),"defensive stack copy");stored.count=1;check(red.count==3,"source unchanged");
        check(RobotGateItemFilter.getGateFilter(station) instanceof ArrayStackOrListFilter,"array filter type");
        check(RobotGateItemFilter.canInteractWithItem(station,s->s.data.equals("red"),ActionRobotFilter.class),"matching parameter");
        check(!RobotGateItemFilter.canInteractWithItem(station,s->false,ActionRobotFilter.class),"nonmatching parameter");
        check(RobotGateItemFilter.canInteractWithItem(station,null,ActionRobotFilter.class),"null filter accepts");
        station.actions.add(new StatementSlot(action,null));
        check(RobotGateItemFilter.canInteractWithItem(station,s->false,ActionRobotFilter.class),"unrestricted matching action");
    }
}''',
    'buildcraft/builders/tile/QuarryFluidProbe.java': '''package buildcraft.builders.tile;
import net.minecraft.world.level.block.Blocks;import net.minecraft.world.level.block.state.BlockState;import net.minecraft.world.level.material.*;
public class QuarryFluidProbe{
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        var empty=new FluidState(Fluids.EMPTY,Blocks.STONE);var water=new FluidState(Fluids.WATER,Blocks.WATER);var oilType=new Fluid();var oil=new FluidState(oilType,Blocks.OIL);
        check(QuarryFluidBlocks.getStandaloneFluid(new BlockState(Blocks.STONE,empty))==Fluids.EMPTY,"dry block");
        check(QuarryFluidBlocks.getStandaloneFluid(new BlockState(Blocks.WATER,water))==Fluids.WATER,"standalone water");
        check(QuarryFluidBlocks.getStandaloneFluid(new BlockState(Blocks.BUBBLE_COLUMN,water))==Fluids.WATER,"bubble column");
        check(QuarryFluidBlocks.getStandaloneFluid(new BlockState(Blocks.STONE,water))==Fluids.EMPTY,"waterlogged solid");
        check(QuarryFluidBlocks.getStandaloneFluid(new BlockState(Blocks.OIL,oil))==oilType,"custom standalone liquid");
    }
}''',
}

class SharedRobotRegistrationAndQuarry(unittest.TestCase):
    def test_all_target_bootstraps_keep_the_same_registrations(self):
        import re
        for target in target_ids(load_properties()):
            with self.subTest(target=target):
                prefix='src/main/java/buildcraft/robotics/'
                entry=read_materialized_java(target,prefix+'BCRobotics.java')
                self.assertIn('RobotAiRegistration.registerRoboticsAI();',entry)
                self.assertNotIn('RobotManager.registerAIRobot(',entry)
                source=read_materialized_java(target,prefix+'RobotAiRegistration.java')
                actual=[f'{cl} {name} {alias or "-"}' for cl,name,alias in re.findall(r'RobotManager\.registerAIRobot\((\w+)\.class,\s*"([^"]+)"(?:,\s*"([^"]+)")?\);',source)]
                self.assertEqual(REGISTRATIONS,actual)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'),'JDK required')
    def test_shared_runtime_helpers(self):
        for target in ('1.19.2-forge','1.20.1-fabric','1.21.1-neoforge','26.3-fabric','26.3-neoforge'):
            with self.subTest(target=target),tempfile.TemporaryDirectory(prefix='bc-shared-robot-quarry-') as tmp:
                root=Path(tmp);sources=dict(STUBS)
                for registration in REGISTRATIONS:
                    cl=registration.split()[0];pkg='boards' if cl.startswith('BoardRobot') else 'ai'
                    sources[f'buildcraft/robotics/{pkg}/{cl}.java']=f'package buildcraft.robotics.{pkg}; public class {cl} {{}}'
                sources.update({p:read_materialized_java(target,'src/main/java/'+p) for p in PRODUCTION})
                paths=[]
                for rel,text in sources.items():
                    path=root/rel;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text,encoding='utf-8');paths.append(str(path))
                compiled=subprocess.run(['javac','--release','17','-d',str(root/'classes'),*paths],capture_output=True,text=True,timeout=30)
                self.assertEqual(0,compiled.returncode,compiled.stderr)
                modern='true' if target not in ('1.19.2-forge','1.20.1-fabric') else 'false'
                for main,args in (
                    ('buildcraft.robotics.RegistrationAndInventoryProbe',REGISTRATIONS),
                    ('buildcraft.robotics.ai.FluidUnloadingProbe',[]),
                    ('buildcraft.robotics.statements.ItemGateFilterProbe',[modern]),
                    ('buildcraft.builders.tile.QuarryFluidProbe',[]),
                ):
                    ran=subprocess.run(['java','-cp',str(root/'classes'),main,*args],capture_output=True,text=True,timeout=15)
                    self.assertEqual(0,ran.returncode,ran.stdout+ran.stderr)

if __name__=='__main__':
    unittest.main()
