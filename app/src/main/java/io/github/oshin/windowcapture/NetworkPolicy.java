// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

final class NetworkPolicy {
    static final String HOST="com.oplus.trafficmonitor", KEY="network_options";
    static void report(org.json.JSONObject data,Boolean enabled,int expanded) throws org.json.JSONException {
        if(!HostConfiguration.reportSwitch(data,enabled))return;
        data.put("network",new org.json.JSONObject().put("enabled",enabled.booleanValue())
                .put("expanded",enabled?expanded:0).put("nativePolicy",true));
    }
    static final class ScreenScope {
        private final ThreadLocal<Boolean> appClassification=new ThreadLocal<>();
        interface Call { Object run() throws Throwable; }
        boolean options(){return appClassification.get()!=null;}
        boolean dataApps(){return Boolean.TRUE.equals(appClassification.get());}
        Object during(boolean classifiesApps,Call call)throws Throwable{
            Boolean previous=appClassification.get();
            appClassification.set(classifiesApps||Boolean.TRUE.equals(previous));
            try{return call.run();}
            finally{if(previous==null)appClassification.remove();else appClassification.set(previous);}
        }
    }
    static boolean eligible(boolean enabled,int uid,boolean internet){int appId=uid%100000;return enabled&&uid>=0&&appId>=10000&&appId<=19999&&internet;}
    // The host and module each package Kotlin. R8 can rewrite Class.forName with
    // a literal Kotlin name to the module's obfuscated class, even with a host loader.
    static java.lang.reflect.Method optionsQuery(Class<?> model, Class<?> context, Class<?> receiver)
            throws NoSuchMethodException {
        if (receiver.isInterface()) for (var method : model.getDeclaredMethods()) {
            if (!"e".equals(method.getName()) || method.getParameterCount()!=3
                    || method.getReturnType()!=Object.class) continue;
            int modifiers=method.getModifiers();
            if (java.lang.reflect.Modifier.isAbstract(modifiers)
                    || java.lang.reflect.Modifier.isStatic(modifiers)) continue;
            Class<?>[] types=method.getParameterTypes();
            if (types[0]==context && types[1]==receiver
                    && "kotlin.coroutines.jvm.internal.ContinuationImpl".equals(types[2].getName()))
                return method;
        }
        throw new NoSuchMethodException("Unexpected TrafficMonitor options query");
    }
    private NetworkPolicy(){}
}
