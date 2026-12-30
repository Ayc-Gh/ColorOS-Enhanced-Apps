// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class WechatOcrBindingTest {
    private interface Continuation {}
    private static final class Factory {
        public final Object i(Continuation c) {
            class CollectOnce implements Continuation {
                CollectOnce(Continuation parent) {}
                public Object invokeSuspend(Object value) { return value; }
            }
            return new CollectOnce(c);
        }
        public final Object k(Object listener, Runnable failure, Continuation c) { return null; }
        public final Object m(Continuation c) {
            class ExtractWithOcr implements Continuation {
                ExtractWithOcr(Continuation parent) {}
                public Object invokeSuspend(Object value) { return value; }
            }
            return new ExtractWithOcr(c);
        }
    }
    private static final class Timed {
        public final Object k(Object listener, Continuation c) { return null; }
        public final void m(Object result) {}
        public final Object n(Continuation c) { return null; }
    }
    private static final class Previous {
        public final Object k(Continuation c) { return null; }
    }
    private static final class Incompatible {
        public final Object i(Continuation c) { return null; }
        public final Object m(Object c) { return null; }
        public static Object m(Continuation c) { return null; }
    }
    private static final class WrongK {
        public final void k(Continuation c) {}
        public final Object m(Continuation c) { return null; }
    }
    private static final class Ambiguous {
        public final Object k(Continuation c) { return null; }
        public final Object m(Continuation c) {
            class State implements Continuation {
                State(Continuation parent) {}
                public Object invokeSuspend(Object value) { return value; }
            }
            return new State(c);
        }
    }
    private static final class WrongConstructor {
        public final Object m(Continuation c) {
            class State implements Continuation {
                public Object invokeSuspend(Object value) { return value; }
            }
            return new State();
        }
    }
    private static final class WrongResume {
        public final Object m(Continuation c) {
            class State implements Continuation {
                State(Continuation parent) {}
                public void invokeSuspend(Object value) {}
            }
            return new State(c);
        }
    }
    private static WechatOcrBinding bind(Class<?> collector, Object state) throws Exception {
        return WechatOcrBinding.resolve(false, collector, Continuation.class, name -> {
            assertEquals(collector.getName() + "$extractWithOcr$1", name);
            if (state == null) throw new ClassNotFoundException(name);
            return state.getClass();
        });
    }
    private static WechatOcrBinding factory() throws Exception {
        return bind(Factory.class, new Factory().m(null));
    }

    @Test public void factoryBindsOnlyTheOcrMethodAndRecognizesItsResumption() throws Exception {
        var collector = new Factory();
        var state = collector.m(null);
        var binding = bind(Factory.class, state);
        assertEquals(Factory.class.getDeclaredMethod("m", Continuation.class), binding.extraction());
        assertFalse(binding.timed());
        assertTrue(binding.factoryLayout());
        assertFalse(binding.resuming(collector.i(null)));
        assertTrue(binding.resuming(state));
        assertFalse(binding.resuming(null));
    }

    @Test public void timedUsesNWithoutConsultingTheFactoryState() throws Exception {
        var binding = WechatOcrBinding.resolve(true, Timed.class, Continuation.class,
                name -> { throw new AssertionError(name); });
        assertTrue(binding.timed());
        assertFalse(binding.factoryLayout());
        assertEquals(Timed.class.getDeclaredMethod("n", Continuation.class), binding.extraction());
        assertThrows(NoSuchMethodException.class, () -> WechatOcrBinding.resolve(
                true, Factory.class, Continuation.class, name -> new Factory().m(null).getClass()));
        assertThrows(NoSuchMethodException.class, () -> bind(Timed.class, null));
    }

    @Test public void previousOneArgumentKRemainsSupported() throws Exception {
        var previous = bind(Previous.class, null);
        assertEquals(Previous.class.getDeclaredMethod("k", Continuation.class), previous.extraction());
        assertFalse(previous.factoryLayout());
    }

    @Test public void originalKHasPriorityEvenWhenMHasAnOcrState() throws Exception {
        var state = new Ambiguous().m(null);
        assertEquals(Ambiguous.class.getDeclaredMethod("m", Continuation.class),
                state.getClass().getEnclosingMethod());
        var binding = WechatOcrBinding.resolve(false, Ambiguous.class, Continuation.class,
                name -> { throw new AssertionError("must not inspect the fallback"); });
        assertEquals(Ambiguous.class.getDeclaredMethod("k", Continuation.class), binding.extraction());
        assertFalse(binding.factoryLayout());
        assertFalse(binding.resuming(state));
    }

    @Test public void incompatibleKDoesNotPermitFallback() {
        assertThrows(NoSuchMethodException.class, () -> WechatOcrBinding.resolve(false,
                WrongK.class, Continuation.class, name -> { throw new AssertionError(name); }));
    }

    @Test public void incompatibleSignaturesAreRejectedBeforeLookingUpTheState() {
        assertThrows(NoSuchMethodException.class, () -> WechatOcrBinding.resolve(false,
                Incompatible.class, Continuation.class, name -> { throw new AssertionError(name); }));
    }

    @Test public void matchingNameAndArityWithoutTheCorrectEnclosingMethodFail() {
        assertThrows(ClassNotFoundException.class, () -> bind(Factory.class, null));
        assertThrows(NoSuchMethodException.class, () -> bind(Factory.class, new Continuation() {}));
        assertThrows(NoSuchMethodException.class, () -> bind(Factory.class, new Factory().i(null)));
        assertThrows(NoSuchMethodException.class, () -> bind(Factory.class, new Ambiguous().m(null)));
    }

    @Test public void malformedStateMachineIsRejected() {
        assertThrows(NoSuchMethodException.class,
                () -> bind(WrongConstructor.class, new WrongConstructor().m(null)));
        assertThrows(NoSuchMethodException.class, () -> bind(WrongResume.class, new WrongResume().m(null)));
    }

    @Test public void factoryRequiresNativeFieldsAndIndependentPaymentEvidence() throws Exception {
        var binding = factory();
        var nativeFields = Map.of("price", "1.00", "paymentStatus", "支付成功");
        String text = "支付成功 实付金额￥1.00";
        assertEquals(PaymentEvidence.verify(text, nativeFields), binding.verify(text, nativeFields));
        assertTrue(binding.verify(text, nativeFields).accepted());
        for (Map<?, ?> invalid : java.util.List.of(Map.of(), Map.of("price", "1.00"),
                Map.of("paymentStatus", "支付成功", "price", " "),
                Map.of("paymentStatus", "支付失败", "price", "1.00"))) {
            var result = binding.verify(text, invalid);
            assertFalse(result.accepted());
            assertTrue(result.values().isEmpty());
            assertNull(result.proof());
        }
        assertFalse(binding.verify("未支付成功 ￥1.00", nativeFields).accepted());
        assertFalse(binding.verify("支付成功 ￥1.00 ￥2.00", nativeFields).accepted());
        assertFalse(binding.verify("支付成功 实付金额1.00USD", nativeFields).accepted());
    }

    @Test public void factoryNeverClearsANativeDuplicate() throws Exception {
        var binding = factory();
        for (var relation : PaymentEvidence.Proof.Relation.values())
            assertFalse(binding.confirmsDistinct(relation));
    }

    @Test public void timedKeepsItsOriginalVerificationPolicy() throws Exception {
        var timed = WechatOcrBinding.resolve(true, Timed.class, Continuation.class,
                name -> { throw new AssertionError(name); });
        for (String text : new String[]{"支付成功 实付金额￥1.00", "交易关闭 ￥1.00", "支付成功 ￥1.00 ￥2.00"})
            assertEquals(PaymentEvidence.verify(text, Map.of()), timed.verify(text, Map.of()));
        for (var relation : PaymentEvidence.Proof.Relation.values())
            assertEquals(relation == PaymentEvidence.Proof.Relation.DIFFERENT, timed.confirmsDistinct(relation));
    }
}
