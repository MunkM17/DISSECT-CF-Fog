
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
public class ContainerPlacementExample {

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


        // 4. Create and start two virtual machines.
        VirtualAppliance va = new VirtualAppliance(
                "va", 800, 0, false, 1_073_741_824L);

        repo.registerObject(va);

        AlterableResourceConstraints vmResources =
                new AlterableResourceConstraints(
                        2, 1, 2_147_483_648L);

        VirtualMachine[] vms =
                pm.requestVM(va, vmResources, repo, 2);

        Timed.simulateUntilLastEvent();

        VirtualMachine vm1 = vms[0];
        VirtualMachine vm2 = vms[1];

        System.out.println("VM 1 state: " + vm1.getState());
        System.out.println("VM 2 state: " + vm2.getState());

        // 5. Create one manager for each VM.
        ContainerManager manager1 = new ContainerManager(vm1);
        ContainerManager manager2 = new ContainerManager(vm2);

        // 6. Register managers in the scheduler.
        ContainerScheduler scheduler = new ContainerScheduler();

        scheduler.addManager(manager1);
        scheduler.addManager(manager2);

        ContainerImage image = new ContainerImage(
                "container-image", 1024, 2000.0);

        AlterableResourceConstraints containerResources =
                new AlterableResourceConstraints(
                        1, 1, 536_870_912L);

        List<Container> containers = new ArrayList<>();
        List<ContainerManager> owners = new ArrayList<>();

        System.out.println("\n--- CONTAINER PLACEMENT ---");

        // 7. Attempt to place five containers.
        for (int i = 1; i <= 5; i++) {

            ContainerManager selected =
                    scheduler.selectManager(containerResources);

            if (selected == null) {

                System.out.println(
                        "Container " + i
                                + ": No available VM");

                continue;
            }

            Container container = selected.createContainer(
                    image, containerResources, 1.0);

            selected.startContainer(container);

            containers.add(container);
            owners.add(selected);

            int vmNumber = selected == manager1 ? 1 : 2;

            System.out.println(
                    "Container " + i
                            + " placed on VM " + vmNumber);

            System.out.println(
                    "VM 1 available CPUs: "
                            + manager1.getAvailableCpus());

            System.out.println(
                    "VM 2 available CPUs: "
                            + manager2.getAvailableCpus());
        }

        // 8. Wait until all containers have started.
        Timed.simulateUntilLastEvent();

        System.out.println("\n--- RESULTS ---");

        System.out.println(
                "Placed containers: " + containers.size() + "/5");

        for (int i = 0; i < containers.size(); i++) {

            System.out.println(
                    "Container " + (i + 1)
                            + " state: "
                            + containers.get(i).getState());
        }

        // 9. Destroy all containers.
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



