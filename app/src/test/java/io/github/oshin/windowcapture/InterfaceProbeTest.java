// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import org.junit.Test;
import static org.junit.Assert.*;

public class InterfaceProbeTest {
    private abstract static class Host {
        public static int key;
        public Object receiver;
        public abstract boolean option();
        public boolean concrete() { return false; }
    }
    @Test public void requiresTheExpectedFieldTypeAndReceiver() throws Exception {
        var key=Host.class.getField("key");
        assertSame(key,InterfaceProbe.field(key,true,int.class));
        assertThrows(NoSuchFieldException.class,()->InterfaceProbe.field(key,false,int.class));
        assertThrows(NoSuchFieldException.class,()->InterfaceProbe.field(key,true,long.class));
        assertThrows(NoSuchFieldException.class,()->InterfaceProbe.field(Host.class.getField("receiver"),false,String.class));
    }
    @Test public void cannotHookAnAbstractDeclaration() throws Exception {
        var method=Host.class.getMethod("concrete");
        assertSame(method,InterfaceProbe.method(method,false,boolean.class));
        assertThrows(NoSuchMethodException.class,()->InterfaceProbe.method(Host.class.getMethod("option"),false,boolean.class));
    }
    @Test public void inaccessibleOrEmptyChoicesAreNotAContract() {
        assertThrows(NoSuchMethodException.class,()->InterfaceProbe.unique(new String[0], name->name));
        assertThrows(NoSuchMethodException.class,()->InterfaceProbe.unique(new String[]{"x","y"}, name->{
            if("x".equals(name)) throw new SecurityException("denied");
            return null;
        }));
    }
    @Test public void unexpectedFailuresAreNotMistakenForMissingOverloads() {
        assertThrows(IllegalStateException.class,()->InterfaceProbe.unique(new Boolean[]{true,false}, key->{
            if (key) throw new IllegalStateException();
            return key;
        }));
    }
}
