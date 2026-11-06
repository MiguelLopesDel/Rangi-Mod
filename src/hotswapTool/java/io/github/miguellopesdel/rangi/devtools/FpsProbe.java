package io.github.miguellopesdel.rangi.devtools;

import com.sun.jdi.Bootstrap;
import com.sun.jdi.Field;
import com.sun.jdi.IntegerValue;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.AttachingConnector;
import com.sun.jdi.connect.Connector;

import java.util.List;
import java.util.Map;

/**
 * Prints the running client's FPS counter (Minecraft.fps) once per second, read over JDWP
 * without pausing the game. Args: port, samples.
 */
public final class FpsProbe {
    private FpsProbe() {
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        int samples = Integer.parseInt(args[1]);
        AttachingConnector connector = Bootstrap.virtualMachineManager().attachingConnectors().stream()
                .filter(c -> c.transport().name().equals("dt_socket")).findFirst().orElseThrow();
        Map<String, Connector.Argument> arguments = connector.defaultArguments();
        arguments.get("hostname").setValue("127.0.0.1");
        arguments.get("port").setValue(Integer.toString(port));
        VirtualMachine vm = connector.attach(arguments);
        try {
            List<ReferenceType> types = vm.classesByName("net.minecraft.client.Minecraft");
            if (types.isEmpty()) {
                System.out.println("[fps] client not found on port " + port);
                return;
            }
            ReferenceType mc = types.get(0);
            Field fps = mc.fieldByName("fps");
            for (int i = 0; i < samples; i++) {
                System.out.println("[fps] " + ((IntegerValue) mc.getValue(fps)).value());
                Thread.sleep(1000);
            }
        } finally {
            vm.dispose();
        }
    }
}
