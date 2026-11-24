
package hu.u_szeged.inf.fog.simulator.demo.simple;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

import hu.mta.sztaki.lpds.cloud.simulator.Timed;
import hu.mta.sztaki.lpds.cloud.simulator.energy.powermodelling.PowerState;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.PhysicalMachine;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.VirtualMachine;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.VMManager.VMManagementException;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.constraints.AlterableResourceConstraints;
import hu.mta.sztaki.lpds.cloud.simulator.io.NetworkNode;
import hu.mta.sztaki.lpds.cloud.simulator.io.Repository;
import hu.mta.sztaki.lpds.cloud.simulator.io.VirtualAppliance;
import hu.mta.sztaki.lpds.cloud.simulator.io.NetworkNode.NetworkException;
import hu.mta.sztaki.lpds.cloud.simulator.util.PowerTransitionGenerator;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.resourcemodel.ConsumptionEventAdapter;
import hu.u_szeged.inf.fog.simulator.container.Container;
import hu.u_szeged.inf.fog.simulator.container.ContainerImage;
import hu.u_szeged.inf.fog.simulator.container.ContainerManager;
import hu.mta.sztaki.lpds.cloud.simulator.DeferredEvent;
/**
 * Simulates the startup of a container inside a virtual machine.
 */
public class ContainerTimedTasksExample  {

    public static void main(String[] args)
            throws NetworkException, VMManagementException {

        // 1. Repository letrehozasa
        long storageSize = 107_374_182_400L;
        long bandwidth = 12_500;

        EnumMap<PowerTransitionGenerator.PowerStateKind,
                Map<String, PowerState>> transitions =
                PowerTransitionGenerator.generateTransitions(
                        20, 200, 300, 10, 20);

        Repository repo = new Repository(
                storageSize,
                "repo",
                bandwidth,
                bandwidth,
                bandwidth,
                new HashMap<String, Integer>(),
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.storage),
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.network));

        repo.setState(NetworkNode.State.RUNNING);

        // 2. Fizikai gep letrehozasa es inditasa
        PhysicalMachine pm = new PhysicalMachine(
                8, 1, 8_589_934_592L,
                repo, 10_000, 10_000,
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.host));

        pm.turnon();
        Timed.simulateUntilLastEvent();

        System.out.println("PM state: " + pm.getState());

        // 3. Virtualis gep letrehozasa
        VirtualAppliance va = new VirtualAppliance(
                "va", 800, 0, false, 1_073_741_824L);

        repo.registerObject(va);

        AlterableResourceConstraints vmResources =
                new AlterableResourceConstraints(
                        4, 1, 4_294_967_296L);

        VirtualMachine vm =
                pm.requestVM(va, vmResources, repo, 1)[0];

        Timed.simulateUntilLastEvent();

        System.out.println("VM state: " + vm.getState());

        // 4. Kontener image letrehozasa
        ContainerImage image = new ContainerImage(
                "container-image",
                1024,
                2000.0);

        // 5. Kontener manager es kontener letrehozasa
        ContainerManager manager = new ContainerManager(vm);

        AlterableResourceConstraints containerResources =
                new AlterableResourceConstraints(
                        1, 1, 536_870_912L);

        Container container = manager.createContainer(
                image,
                containerResources,
                1.0);

        System.out.println(
                "Container created: " + container.getState());

        // 6. Kontener inditasa
        long startTime = Timed.getFireCount();

        manager.startContainer(container);

        System.out.println(
                "Container starting: " + container.getState());

        // 7. Szimulacio futtatasa
        Timed.simulateUntilLastEvent();

        long endTime = Timed.getFireCount();

        System.out.println(
                "Container after startup: " + container.getState());

        System.out.println(
                "Startup simulation time: " + (endTime - startTime));

// 8. Execute an application task inside the container
        System.out.println("\n--- APPLICATION TASK ---");


        // 8. Execute application tasks at different times
        System.out.println("\n--- TIMED APPLICATION TASKS ---");

        final long simulationStart = Timed.getFireCount();

        // Task 1 starts immediately.
        final long firstStart = Timed.getFireCount();

        manager.submitTask(
                container,
                10_000.0,
                new ConsumptionEventAdapter() {

                    @Override
                    public void conComplete() {
                        System.out.println(
                                "Task 1 completed at: "
                                        + (Timed.getFireCount()
                                        - simulationStart));

                        System.out.println(
                                "Task 1 execution time: "
                                        + (Timed.getFireCount()
                                        - firstStart));
                    }
                });

        System.out.println("Task 1 started at: 0");

        // Task 2 arrives 12000 ticks later.
        new DeferredEvent(12_000) {

            @Override
            protected void eventAction() {

                final long secondStart = Timed.getFireCount();

                System.out.println(
                        "Task 2 started at: "
                                + (secondStart - simulationStart));

                manager.submitTask(
                        container,
                        20_000.0,
                        new ConsumptionEventAdapter() {

                            @Override
                            public void conComplete() {
                                System.out.println(
                                        "Task 2 completed at: "
                                                + (Timed.getFireCount()
                                                - simulationStart));

                                System.out.println(
                                        "Task 2 execution time: "
                                                + (Timed.getFireCount()
                                                - secondStart));
                            }
                        });
            }
        };

        // Execute all scheduled simulation events.
        Timed.simulateUntilLastEvent();

        System.out.println(
                "Container after tasks: " + container.getState());


// Process simulation events until the task finishes.
        Timed.simulateUntilLastEvent();

        System.out.println(
                "Container after task: " + container.getState());

        // 8. Kontener torlese
        manager.destroyContainer(container);

        System.out.println(
                "Container destroyed: " + container.getState());
    }
}
