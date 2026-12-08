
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
import java.util.TreeMap;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;

import hu.mta.sztaki.lpds.cloud.simulator.DeferredEvent;
import hu.u_szeged.inf.fog.simulator.container.trace.AlibabaTraceLoader;
import hu.u_szeged.inf.fog.simulator.container.trace.ContainerEventTraceLoader;
import hu.u_szeged.inf.fog.simulator.container.trace.ContainerEventTraceLoader.ContainerEvent;
import hu.u_szeged.inf.fog.simulator.container.trace.ContainerEventTraceLoader.EventType;
import java.io.IOException;
import java.util.*;
/**
 * Simulates container application tasks loaded from a CSV trace.
 */
public class AlibabaPlacementExample{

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
                64, 1, 128L * 1024 * 1024 * 1024,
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
                        32, 1, 64L * 1024 * 1024 * 1024);

        AlterableResourceConstraints vm2Resources =
                new AlterableResourceConstraints(
                        16, 1, 32L * 1024 * 1024 * 1024);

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


        // 6. Load container lifecycle events.
        if (args.length == 0) {
            throw new IllegalArgumentException(
                    "Missing Alibaba trace file path");
        }

        List<ContainerEvent> events =
                AlibabaTraceLoader.load(
                        args[0],
                        8,
                        64L * 1024 * 1024 * 1024);

        System.out.println("Loaded events: " + events.size());

        // Compare both strategies using the same trace.
        runPlacement(scheduler, manager1, manager2,
                image, events, false);

        runPlacement(scheduler, manager1, manager2,
                image, events, true);
    }

    /**
     * Executes a trace-driven container placement experiment.
     */
    private static void runPlacement(
            ContainerScheduler scheduler,
            ContainerManager manager1,
            ContainerManager manager2,
            ContainerImage image,
            List<ContainerEvent> events,
            boolean bestFit) {

        String strategy = bestFit ? "BEST FIT" : "FIRST FIT";

        System.out.println("\n--- " + strategy + " TRACE ---");

        final long traceStart = Timed.getFireCount();

        PlacementRun run = new PlacementRun(
                scheduler, manager1, image,
                bestFit, traceStart);

        // Group events by timestamp.
        Map<Long, List<ContainerEvent>> eventsByTime =
                new TreeMap<>();

        for (ContainerEvent event : events) {

            eventsByTime.computeIfAbsent(
                    event.timestamp,
                    time -> new ArrayList<>()).add(event);
        }

        // Schedule all container events.
        for (Map.Entry<Long, List<ContainerEvent>> entry
                : eventsByTime.entrySet()) {

            final List<ContainerEvent> batch =
                    entry.getValue();

            if (entry.getKey() == 0) {

                for (ContainerEvent event : batch) {
                    run.handleEvent(event);
                }

            } else {

                new DeferredEvent(entry.getKey()) {

                    @Override
                    protected void eventAction() {

                        for (ContainerEvent event : batch) {
                            run.handleEvent(event);
                        }
                    }
                };
            }
        }

        Timed.simulateUntilLastEvent();

        System.out.println("\n--- " + strategy + " RESULTS ---");

        System.out.println(
                "Placed containers: " + run.placed);

        System.out.println(
                "Rejected containers: " + run.rejected);

        System.out.println(
                "Removed containers: " + run.removed);

        System.out.println(
                "Skipped REMOVE events: " + run.skippedRemovals);

        System.out.println(
                "Remaining containers: " + run.containers.size());

        // Release any remaining containers.
        run.cleanup();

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

    /**
     * Manages the container events of one trace experiment.
     */
    private static class PlacementRun {

        private final ContainerScheduler scheduler;
        private final ContainerManager manager1;
        private final ContainerImage image;
        private final boolean bestFit;
        private final long traceStart;

        private final Map<String, Container> containers =
                new HashMap<>();

        private final Map<String, ContainerManager> owners =
                new HashMap<>();

        private int placed = 0;
        private int rejected = 0;
        private int removed = 0;
        private int skippedRemovals = 0;

        public PlacementRun(
                ContainerScheduler scheduler,
                ContainerManager manager1,
                ContainerImage image,
                boolean bestFit,
                long traceStart) {

            this.scheduler = scheduler;
            this.manager1 = manager1;
            this.image = image;
            this.bestFit = bestFit;
            this.traceStart = traceStart;
        }

        /**
         * Processes an arriving container event.
         */
        public void handleEvent(ContainerEvent event) {

            long time = Timed.getFireCount() - traceStart;

            System.out.println(
                    event.type + " " + event.containerId
                            + " at: " + time);

            if (event.type == EventType.CREATE) {
                createContainer(event);
            } else {
                removeContainer(event.containerId);
            }
        }

        /**
         * Selects a VM and creates a container.
         */
        private void createContainer(ContainerEvent event) {

            AlterableResourceConstraints resources =
                    new AlterableResourceConstraints(
                            event.cpuRequest,
                            1,
                            event.memoryRequest);

            ContainerManager selected;

            if (bestFit) {
                selected =
                        scheduler.selectBestFitManager(resources);
            } else {
                selected =
                        scheduler.selectManager(resources);
            }

            if (selected == null) {

                rejected++;

                System.out.println(
                        event.containerId + ": No available VM");

                return;
            }

            Container container = selected.createContainer(
                    image, resources, event.cpuRequest);

            selected.startContainer(container);

            containers.put(event.containerId, container);
            owners.put(event.containerId, selected);

            placed++;

            int vmNumber = selected == manager1 ? 1 : 2;

            System.out.println(
                    event.containerId
                            + " placed on VM " + vmNumber);
        }

        /**
         * Removes a container and releases its resources.
         */
        private void removeContainer(String containerId) {

            Container container =
                    containers.remove(containerId);

            ContainerManager owner =
                    owners.remove(containerId);

            if (container == null) {

                skippedRemovals++;

                System.out.println(
                        containerId + ": REMOVE skipped");

                return;
            }

            owner.destroyContainer(container);

            removed++;

            System.out.println(
                    containerId + " state: "
                            + container.getState());
        }

        /**
         * Releases all remaining container resources.
         */
        public void cleanup() {

            for (String id : containers.keySet()) {

                owners.get(id).destroyContainer(
                        containers.get(id));
            }

            containers.clear();
            owners.clear();
        }
    }
}

