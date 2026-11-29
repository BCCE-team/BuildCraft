package buildcraft.lib.compat.neoforge263.items.wrapper;
import buildcraft.lib.compat.neoforge263.items.IItemHandlerModifiable;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
public final class RecipeWrapper implements Container {
    private final IItemHandlerModifiable handler;
    public RecipeWrapper(IItemHandlerModifiable handler){this.handler=handler;}
    public int getContainerSize(){return handler.getSlots();}
    public boolean isEmpty(){for(int i=0;i<getContainerSize();i++)if(!getItem(i).isEmpty())return false;return true;}
    public ItemStack getItem(int i){return handler.getStackInSlot(i);}
    public ItemStack removeItem(int i,int amount){return handler.extractItem(i,amount,false);}
    public ItemStack removeItemNoUpdate(int i){ItemStack old=getItem(i);handler.setStackInSlot(i,ItemStack.EMPTY);return old;}
    public void setItem(int i,ItemStack stack){handler.setStackInSlot(i,stack);}
    public void setChanged(){}
    public boolean stillValid(Player player){return true;}
    public void clearContent(){for(int i=0;i<getContainerSize();i++)setItem(i,ItemStack.EMPTY);}
}