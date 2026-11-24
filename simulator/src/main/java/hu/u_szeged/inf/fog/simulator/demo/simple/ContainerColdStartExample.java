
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

import hu.u_szeged.inf.fog.simulator.container.Container;
import hu.u_szeged.inf.fog.simulator.container.ContainerImage;
import hu.u_szeged.inf.fog.simulator.container.ContainerManager;

/**
 * Compares container startup with and without image transfer.
 */
public class ContainerColdStartExample {

    public static void main(String[] args)
            throws NetworkException, VMManagementException {

        // 1. Power model and repository configuration
        long storageSize = 107_374_182_400L;
        long bandwidth = 12_500;

        EnumMap<PowerTransitionGenerator.PowerStateKind,
                Map<String, PowerState>> transitions =
                PowerTransitionGenerator.generateTransitions(
                        20, 200, 300, 10, 20);

        HashMap<String, Integer> latencyMap = new HashMap<>();
        latencyMap.put("repo", 5);
        latencyMap.put("imageRepo", 5);

        // Local repository of the physical machine
        Repository repo = new Repository(
                storageSize, "repo",
                bandwidth, bandwidth, bandwidth,
                latencyMap,
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.storage),
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.network));

        // Remote repository containing container images
        Repository imageRepo = new Repository(
                storageSize, "imageRepo",
                bandwidth, bandwidth, bandwidth,
                latencyMap,
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.storage),
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.network));

        repo.setState(NetworkNode.State.RUNNING);
        imageRepo.setState(NetworkNode.State.RUNNING);

        // 2. Create and start physical machine
        PhysicalMachine pm = new PhysicalMachine(
                8, 1, 8_589_934_592L,
                repo, 10_000, 10_000,
                transitions.get(
                        PowerTransitionGenerator.PowerStateKind.host));

        pm.turnon();
        Timed.simulateUntilLastEvent();

        System.out.println("PM state: " + pm.getState());

        // 3. Create and start virtual machine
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

        // 4. Create an image in the remote repository
        ContainerImage image = new ContainerImage(
                "container-image", 1_048_576L, 1000.0);

        imageRepo.registerObject(image);

        ContainerManager manager = new ContainerManager(vm);

        AlterableResourceConstraints containerResources =
                new AlterableResourceConstraints(
                        1, 1, 536_870_912L);

        // 5. Cold start: image transfer is required
        Container coldContainer = manager.createContainer(
                image, containerResources, 1.0);

        System.out.println("\n--- COLD START ---");

        System.out.println("Source: " + imageRepo.contents());
        System.out.println("Target before pull: " + repo.contents());

        final long coldStart = Timed.getFireCount();

// The manager handles image transfer and startup.
        manager.startContainer(coldContainer, imageRepo, repo);

        System.out.println(
                "Cold container state: " + coldContainer.getState());

        Timed.simulateUntilLastEvent();

        Timed.simulateUntilLastEvent();

        long coldEnd = Timed.getFireCount();
        long coldDuration = coldEnd - coldStart;

        System.out.println(
                "Cold container final state: "
                        + coldContainer.getState());

        System.out.println(
                "Cold startup time: " + coldDuration);

        System.out.println(
                "Target after pull: " + repo.contents());

        if (coldContainer.getState() != Container.State.RUNNING) {
            throw new IllegalStateException(
                    "Cold container did not start");
        }

        // 6. Cache hit: image is already available
        Container warmContainer = manager.createContainer(
                image, containerResources, 1.0);

        System.out.println("\n--- CACHE HIT ---");

        long warmStart = Timed.getFireCount();

        manager.startContainer(warmContainer, imageRepo, repo);

        Timed.simulateUntilLastEvent();

        long warmEnd = Timed.getFireCount();
        long warmDuration = warmEnd - warmStart;

        System.out.println(
                "Warm container final state: "
                        + warmContainer.getState());

        System.out.println(
                "Warm startup time: " + warmDuration);

        // 7. Compare results
        System.out.println("\n--- RESULTS ---");

        System.out.println("Cold start: " + coldDuration);
        System.out.println("Cache hit: " + warmDuration);
        System.out.println(
                "Difference: " + (coldDuration - warmDuration));

        // 8. Destroy containers
        manager.destroyContainer(coldContainer);
        manager.destroyContainer(warmContainer);

        System.out.println(
                "Cold container destroyed: "
                        + coldContainer.getState());

        System.out.println(
                "Warm container destroyed: "
                        + warmContainer.getState());
    }
}
