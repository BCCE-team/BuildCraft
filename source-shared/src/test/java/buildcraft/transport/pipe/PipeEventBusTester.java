package buildcraft.transport.pipe;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import buildcraft.transport.internal.pipe.PipeEvent;
import buildcraft.transport.internal.pipe.PipeEventPriority;
import buildcraft.transport.internal.pipe.PipeEventHandler;
import buildcraft.transport.internal.pipe.PipeEventItem;

public class PipeEventBusTester {
    @Test
    void registeringAndUnregisteringAHandlerChangesDispatch() {
        PipeEventBus bus = new PipeEventBus();
        Assertions.assertEquals(0, fire(bus).targetSpeed, 0.00001);

        bus.registerHandler(this);
        Assertions.assertEquals(1, fire(bus).targetSpeed, 0.00001);

        bus.unregisterHandler(this);
        Assertions.assertEquals(0, fire(bus).targetSpeed, 0.00001);
    }

    @PipeEventHandler
    public void modifySpeed(PipeEventItem.ModifySpeed event) {
        event.targetSpeed = 1;
    }

    @Test
    void inheritedHandlersDispatchToOverrides() {
        PipeEventBus baseBus = new PipeEventBus();
        baseBus.registerHandler(new Base());
        Assertions.assertEquals(2, fire(baseBus).targetSpeed, 0.00001);

        PipeEventBus subBus = new PipeEventBus();
        subBus.registerHandler(new Sub());
        Assertions.assertEquals(3, fire(subBus).targetSpeed, 0.00001);
    }

    private static PipeEventItem.ModifySpeed fire(PipeEventBus bus) {
        PipeEventItem.ModifySpeed event = new PipeEventItem.ModifySpeed(null, null, null, 1);
        bus.fireEvent(event);
        return event;
    }

    public static class Base {
        @PipeEventHandler
        public void modifySpeed(PipeEventItem.ModifySpeed event) {
            event.targetSpeed = 2;
        }
    }

    public static class Sub extends Base {
        @Override
        public void modifySpeed(PipeEventItem.ModifySpeed event) {
            event.targetSpeed = 3;
        }
    }

    @Test
    void matchingHandlersPreservePriorityInheritanceAndCancellation() {
        PipeEventBus bus = new PipeEventBus();
        RecordingHandler h = new RecordingHandler();
        Assertions.assertFalse(bus.hasHandlers(TestEvent.class));
        bus.registerHandler(h);
        Assertions.assertTrue(bus.hasHandlers(TestEvent.class));
        for (int i = 0; i < 2; i++) {
            TestEvent event = new TestEvent();
            Assertions.assertTrue(bus.fireEvent(event));
            Assertions.assertEquals(List.of("pre", "post"), event.order);
        }
        Assertions.assertFalse(bus.hasHandlers(UnrelatedEvent.class));
        Assertions.assertFalse(bus.fireEvent(new UnrelatedEvent()));
        bus.unregisterHandler(h);
        Assertions.assertFalse(bus.hasHandlers(TestEvent.class));
        Assertions.assertFalse(bus.fireEvent(new TestEvent()));
    }

    @Test
    void handlerMutationInvalidatesNextDispatchButNotCurrentSnapshot() {
        PipeEventBus bus = new PipeEventBus();
        PostHandler post = new PostHandler();
        bus.registerHandler(post);
        bus.registerHandler(new RemovingHandler(bus, post));
        TestEvent first = new TestEvent();
        Assertions.assertTrue(bus.fireEvent(first));
        Assertions.assertEquals(List.of("remove", "late"), first.order);
        TestEvent second = new TestEvent();
        Assertions.assertTrue(bus.fireEvent(second));
        Assertions.assertEquals(List.of("remove"), second.order);
        bus.registerHandler(post);
        TestEvent third = new TestEvent();
        bus.fireEvent(third);
        Assertions.assertEquals(List.of("remove", "late"), third.order);
    }

    public static class ParentEvent extends PipeEvent {
        public final List<String> order = new ArrayList<>();
        public ParentEvent() { super(true, null); }
    }

    public static class TestEvent extends ParentEvent { }

    public static class UnrelatedEvent extends PipeEvent {
        public UnrelatedEvent() { super(null); }
    }

    public static class RecordingHandler {
        @PipeEventHandler(priority = PipeEventPriority.PRE)
        public void pre(ParentEvent event) { event.order.add("pre"); event.cancel(); }

        @PipeEventHandler
        public void skipped(TestEvent event) { event.order.add("normal"); }

        @PipeEventHandler(priority = PipeEventPriority.POST, receiveCancelled = true)
        public void post(TestEvent event) { event.order.add("post"); }
    }

    public static class PostHandler {
        @PipeEventHandler(priority = PipeEventPriority.POST)
        public void post(TestEvent event) { event.order.add("late"); }
    }

    public static class RemovingHandler {
        private final PipeEventBus bus;
        private final PostHandler post;

        public RemovingHandler(PipeEventBus bus, PostHandler post) {
            this.bus = bus;
            this.post = post;
        }

        @PipeEventHandler(priority = PipeEventPriority.PRE)
        public void remove(TestEvent event) {
            event.order.add("remove");
            bus.unregisterHandler(post);
        }
    }
}
