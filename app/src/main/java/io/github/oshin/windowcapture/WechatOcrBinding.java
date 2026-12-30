// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;

/** The collector callback used by both verification and optional diagnostics. */
record WechatOcrBinding(boolean timed, Method extraction, Class<?> factoryResume) {
    static WechatOcrBinding resolve(boolean timed, Class<?> collector, Class<?> continuation,
            InterfaceProbe.Resolver<String, Class<?>> lookup) throws ReflectiveOperationException {
        Method original;
        try {
            original = collector.getDeclaredMethod(timed ? "n" : "k", continuation);
        } catch (NoSuchMethodException missing) {
            if (timed) throw missing;
            return factory(collector, continuation, lookup);
        }
        // A present but incompatible original method must never trigger a fallback.
        if (original.getReturnType() != Object.class) throw new NoSuchMethodException(original.toString());
        return new WechatOcrBinding(timed, original, null);
    }

    private static WechatOcrBinding factory(Class<?> collector, Class<?> continuation,
            InterfaceProbe.Resolver<String, Class<?>> lookup) throws ReflectiveOperationException {
        // On the factory layout k takes two listeners and a continuation. Both i and m
        // take a continuation, but only m encloses the extractWithOcr state machine.
        Method method = InterfaceProbe.method(collector.getDeclaredMethod("m", continuation),
                false, Object.class);
        Class<?> resume = lookup.resolve(collector.getName() + "$extractWithOcr$1");
        if (!Modifier.isPublic(method.getModifiers()) || !Modifier.isFinal(method.getModifiers())
                || !continuation.isInterface() || !continuation.isAssignableFrom(resume)
                || !method.equals(resume.getEnclosingMethod()))
            throw new NoSuchMethodException("Unrecognized extractWithOcr continuation");
        resume.getDeclaredConstructor(collector, continuation);
        InterfaceProbe.method(resume.getDeclaredMethod("invokeSuspend", Object.class), false, Object.class);
        return new WechatOcrBinding(false, method, resume);
    }

    boolean factoryLayout() { return factoryResume != null; }

    boolean resuming(Object caller) { return factoryLayout() && factoryResume.isInstance(caller); }

    boolean confirmsDistinct(PaymentEvidence.Proof.Relation relation) {
        // A native duplicate is always final on the factory layout.
        return !factoryLayout() && relation == PaymentEvidence.Proof.Relation.DIFFERENT;
    }

    PaymentEvidence.Result verify(String text, Map<?, ?> nativeValues) {
        // The factory parser returns an empty map on failure. Never turn it into a success.
        if (factoryLayout()) {
            if (!"支付成功".equals(nativeValues.get("paymentStatus")))
                return new PaymentEvidence.Result(Map.of(), "STATUS_NOT_CONFIRMED", false, null);
            if (!(nativeValues.get("price") instanceof String price) || price.isBlank())
                return new PaymentEvidence.Result(Map.of(), "AMOUNT_NOT_CONFIRMED", false, null);
        }
        return PaymentEvidence.verify(text, nativeValues);
    }
}
