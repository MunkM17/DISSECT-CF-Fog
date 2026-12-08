
package hu.u_szeged.inf.fog.simulator.demo.simple;

import hu.mta.sztaki.lpds.cloud.simulator.Timed;
import hu.mta.sztaki.lpds.cloud.simulator.energy.powermodelling.PowerState;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.PhysicalMachine;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.VMManager.VMManagementException;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.VirtualMachine;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.constraints.AlterableResourceConstraints;
import hu.mta.sztaki.lpds.cloud.simulator.io.NetworkNode;
import hu.mta.sztaki.lpds.cloud.simulator.io.NetworkNode.NetworkException;
import hu.mta.sztaki.lpds.cloud.simulator.io.Repository;
import hu.mta.sztaki.lpds.cloud.simulator.io.VirtualAppliance;
import hu.mta.sztaki.lpds.cloud.simulator.util.PowerTransitionGenerator;
import hu.u_szeged.inf.fog.simulator.container.Container;
import hu.u_szeged.inf.fog.simulator.container.ContainerImage;
import hu.u_szeged.inf.fog.simulator.container.ContainerManager;
import hu.u_szeged.inf.fog.simulator.container.ContainerScheduler;

import java.io.IOException;
import java.util.*;
/**
 * Simulates container application tasks loaded from a CSV trace.
 */
public class ContainerPlacementComparisonExample {

    public static void main(String[] args)
            throws NetworkException, VMManagementException, IOException {

        // 2. Create the simulation environment
        long storageSize = 107_374_182_400L;
        long bandwidth = 12_500;

        EnumMap<PowerTransitionGenerator.PowerStateKind,
                Map<String, PowerState>> transitions =
                PowerTransitionGenerator.generateTransitions(
                        20, 200, 300, 10, 20);

        Repository repo = new Repository(
                storageSize, "repo",
                bandwidth, bandwidth, bandwidth,
                new HashMap<String, Integer>(),
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.storage),
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.network));

        repo.setState(NetworkNode.State.RUNNING);

        // 3. Create and start physical machine
        PhysicalMachine pm = new PhysicalMachine(
                8, 1, 8_589_934_592L,
                repo, 10_000, 10_000,
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.host));

        pm.turnon();
        Timed.simulateUntilLastEvent();

        System.out.println("PM state: " + pm.getState());



        // 4. Create two virtual machines with different capacities.
        VirtualAppliance va = new VirtualAppliance(
                "va", 800, 0, false, 1_073_741_824L);

        repo.registerObject(va);

        AlterableResourceConstraints vm1Resources =
                new AlterableResourceConstraints(
                        4, 1, 4_294_967_296L);

        AlterableResourceConstraints vm2Resources =
                new AlterableResourceConstraints(
                        2, 1, 2_147_483_648L);

        VirtualMachine vm1 =
                pm.requestVM(va, vm1Resources, repo, 1)[0];

        VirtualMachine vm2 =
                pm.requestVM(va, vm2Resources, repo, 1)[0];

        Timed.simulateUntilLastEvent();

        System.out.println("VM 1 state: " + vm1.getState());
        System.out.println("VM 2 state: " + vm2.getState());

        // 5. Create managers and scheduler.
        ContainerManager manager1 = new ContainerManager(vm1);
        ContainerManager manager2 = new ContainerManager(vm2);

        ContainerScheduler scheduler = new ContainerScheduler();

        scheduler.addManager(manager1);
        scheduler.addManager(manager2);

        ContainerImage image = new ContainerImage(
                "container-image", 1024, 2000.0);

        // 6. Compare the placement strategies.
        runPlacement(scheduler, manager1, manager2, image, false);

        runPlacement(scheduler, manager1, manager2, image, true);
    }

    /**
     * Executes a container placement experiment.
     */
    private static void runPlacement(
            ContainerScheduler scheduler,
            ContainerManager manager1,
            ContainerManager manager2,
            ContainerImage image,
            boolean bestFit) {

        String strategy = bestFit ? "BEST FIT" : "FIRST FIT";

        System.out.println("\n--- " + strategy + " ---");

        // CPU requirements of the three containers.
        int[] cpuRequests = {1, 1, 4};

        List<Container> containers = new ArrayList<>();
        List<ContainerManager> owners = new ArrayList<>();

        for (int i = 0; i < cpuRequests.length; i++) {

            int cpu = cpuRequests[i];

            AlterableResourceConstraints resources =
                    new AlterableResourceConstraints(
                            cpu, 1, 536_870_912L);

            ContainerManager selected;

            if (bestFit) {
                selected =
                        scheduler.selectBestFitManager(resources);
            } else {
                selected =
                        scheduler.selectManager(resources);
            }

            // Reject the container if no suitable VM exists.
            if (selected == null) {

                System.out.println(
                        "Container " + (i + 1)
                                + ": No available VM");

                continue;
            }

            // Create and start the container.
            Container container = selected.createContainer(
                    image, resources, cpu);

            selected.startContainer(container);

            containers.add(container);
            owners.add(selected);

            int vmNumber = selected == manager1 ? 1 : 2;

            System.out.println(
                    "Container " + (i + 1)
                            + " placed on VM " + vmNumber);

            System.out.println(
                    "VM 1 available CPUs: "
                            + manager1.getAvailableCpus());

            System.out.println(
                    "VM 2 available CPUs: "
                            + manager2.getAvailableCpus());
        }

        // Wait until all placed containers have started.
        Timed.simulateUntilLastEvent();

        System.out.println("\n--- " + strategy + " RESULTS ---");

        System.out.println(
                "Placed containers: "
                        + containers.size()
                        + "/" + cpuRequests.length);

        int running = 0;

        for (Container container : containers) {
            if (container.getState() == Container.State.RUNNING) {
                running++;
            }
        }

        System.out.println("Running containers: " + running);

        System.out.println(
                "Rejected containers: "
                        + (cpuRequests.length - containers.size()));

        // Release all resources before the next experiment.
        for (int i = 0; i < containers.size(); i++) {

            owners.get(i).destroyContainer(containers.get(i));
        }

        System.out.println("\n--- AFTER CLEANUP ---");

        System.out.println(
                "VM 1 available CPUs: "
                        + manager1.getAvailableCpus());

        System.out.println(
                "VM 2 available CPUs: "
                        + manager2.getAvailableCpus());

        System.out.println(
                "VM 1 available memory: "
                        + manager1.getAvailableMemory());

        System.out.println(
                "VM 2 available memory: "
                        + manager2.getAvailableMemory());
    }
}





