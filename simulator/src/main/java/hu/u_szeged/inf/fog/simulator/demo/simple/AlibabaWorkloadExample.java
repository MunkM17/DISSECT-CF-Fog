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
import java.util.EnumMap;
import java.util.TreeMap;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Locale;

import hu.mta.sztaki.lpds.cloud.simulator.DeferredEvent;
import hu.u_szeged.inf.fog.simulator.container.trace.AlibabaTraceLoader;
import hu.u_szeged.inf.fog.simulator.container.trace.ContainerEventTraceLoader.ContainerEvent;
import hu.u_szeged.inf.fog.simulator.container.trace.ContainerEventTraceLoader.EventType;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.StringJoiner;

import hu.u_szeged.inf.fog.simulator.container.trace.AlibabaUsageTraceLoader;

import hu.u_szeged.inf.fog.simulator.container.trace.AlibabaUsageTraceLoader.UsageSample;

import hu.mta.sztaki.lpds.cloud.simulator.iaas.resourcemodel.ConsumptionEventAdapter;
/**
 * Simulates container application tasks loaded from a CSV trace.
 */
public class AlibabaWorkloadExample {
    private static boolean verbose = true;

    // Print detailed trace information when enabled.
    private static void log(String message) {
        if (verbose) {
            System.out.println(message);
        }
    }
    public static void main(String[] args)

            throws NetworkException, VMManagementException, IOException {
        // Scale the available simulation resources.
        int capacityMultiplier = args.length > 4
                ? Integer.parseInt(args[4]) : 1;

        if (capacityMultiplier <= 0) {
            throw new IllegalArgumentException(
                    "Invalid capacity multiplier");
        }
        verbose = args.length > 5
                ? Boolean.parseBoolean(args[5]) : true;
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
                64 * capacityMultiplier, 1,
                128L * 1024 * 1024 * 1024 * capacityMultiplier,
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
                        32 * capacityMultiplier,
                        1,
                        64L * 1024 * 1024 * 1024 * capacityMultiplier);

        AlterableResourceConstraints vm2Resources =
                new AlterableResourceConstraints(
                        16 * capacityMultiplier,
                        1,
                        32L * 1024 * 1024 * 1024 * capacityMultiplier);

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
        // Read optional simulation parameters.
        int maxEvents = args.length > 1
                ? Integer.parseInt(args[1]) : 8;

        long windowStart = args.length > 2
                ? Long.parseLong(args[2]) : 39600;

        int windows = args.length > 3
                ? Integer.parseInt(args[3]) : 3;



        // Display the experiment configuration.
        System.out.println("\n--- SIMULATION CONFIGURATION ---");
        System.out.println("Maximum events: " + maxEvents);
        System.out.println("Usage window start: " + windowStart);
        System.out.println("Usage windows: " + windows);
        System.out.println(
                "Capacity multiplier: " + capacityMultiplier);

        System.out.println(
                "Total available CPUs: "
                        + 48L * capacityMultiplier);

        AlibabaTraceLoader.LoadedTrace trace =
                AlibabaTraceLoader.loadWithOrigin(
                        args[0],
                        maxEvents,
                        64L * 1024 * 1024 * 1024);

        List<ContainerEvent> events = trace.events();

        if (events.isEmpty()) {
            throw new IllegalArgumentException(
                    "No container events found");
        }

        long traceOrigin = trace.traceOrigin();

        System.out.println("Trace origin: " + traceOrigin);

        System.out.println("Loaded events: " + events.size());
        // Load real CPU usage measurements.
        String usagePath = Path.of(args[0])
                .resolveSibling("container_usage.csv")
                .toString();

        List<UsageSample> samples =
                AlibabaUsageTraceLoader.load(
                        usagePath,
                        events,
                        traceOrigin,
                        windowStart,
                        windows);

        System.out.println(
                "Loaded usage samples: " + samples.size());

        // Compare both strategies using the same trace.
        String firstFit = runPlacement(scheduler, manager1, manager2,
                image, events, samples, false);

        String bestFit = runPlacement(scheduler, manager1, manager2,
                image, events, samples, true);

        // The optional seventh argument enables CSV export.
        if (args.length > 6) {
            Path output = Path.of(args[6]).toAbsolutePath().normalize();
            if (output.equals(Path.of(args[0]).toAbsolutePath().normalize())
                    || output.equals(Path.of(usagePath).toAbsolutePath().normalize())
                    || (Files.exists(output) && (Files.isSameFile(output, Path.of(args[0]))
                    || Files.isSameFile(output, Path.of(usagePath))))) {
                throw new IllegalArgumentException("Output must not overwrite an input trace");
            }
            String configuration = csvRow(maxEvents, events.size(),
                    traceOrigin, windowStart, windows, capacityMultiplier,
                    samples.size());
            String header = "max_events,loaded_events,trace_origin_s,window_start_s,"
                    + "windows,capacity_multiplier,loaded_samples,strategy,"
                    + "placed,rejected,removed,skipped_removals,remaining,"
                    + "completed_tasks,skipped_samples,total_processing_work,"
                    + "placement_success_pct,sample_completion_pct,"
                    + "avg_execution_ms,min_execution_ms,max_execution_ms,"
                    + "vm1_remaining,vm1_total_cpus,vm1_reserved_cpus,"
                    + "vm1_total_memory_bytes,vm1_reserved_memory_bytes,"
                    + "vm1_completed_tasks,vm1_processing_work,"
                    + "vm2_remaining,vm2_total_cpus,vm2_reserved_cpus,"
                    + "vm2_total_memory_bytes,vm2_reserved_memory_bytes,"
                    + "vm2_completed_tasks,vm2_processing_work";
            Files.write(output, List.of(header,
                    configuration + "," + firstFit,
                    configuration + "," + bestFit), StandardCharsets.UTF_8);
            System.out.println("\nCSV results saved: " + output);
        }
    }

    /**
     * Executes a trace-driven container placement experiment.
     */
    private static String runPlacement(
            ContainerScheduler scheduler,
            ContainerManager manager1,
            ContainerManager manager2,
            ContainerImage image,
            List<ContainerEvent> events,
            List<UsageSample> samples,
            boolean bestFit) {

        String strategy = bestFit ? "BEST FIT" : "FIRST FIT";

        System.out.println("\n--- " + strategy + " TRACE ---");

        // Save the empty VM capacities before this experiment.
        double vm1Cpus = manager1.getAvailableCpus();
        double vm2Cpus = manager2.getAvailableCpus();
        long vm1Memory = manager1.getAvailableMemory();
        long vm2Memory = manager2.getAvailableMemory();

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

        // Schedule real CPU usage measurements.
        for (final UsageSample sample : samples) {

            new DeferredEvent(sample.timestamp) {

                @Override
                protected void eventAction() {
                    run.handleUsage(sample);
                }
            };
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

        System.out.println(
                "Completed workload tasks: "
                        + run.completedTasks);

        System.out.println(
                "Skipped usage samples: "
                        + run.skippedUsageSamples);

        System.out.println(
                "Total processing work: "
                        + run.totalProcessingWork);
        // Print statistics before cleanup releases the reservations.
        System.out.println("\n--- " + strategy + " STATISTICS ---");
        System.out.println("Placement success: "
                + percent(run.placed, run.placed + run.rejected));
        System.out.println("Usage sample completion: "
                + percent(run.completedTasks, samples.size()));

        if (run.completedTasks > 0) {
            System.out.printf(Locale.ROOT,
                    "Average execution time: %.2f ms%n",
                    (double) run.totalExecutionTime / run.completedTasks);
            System.out.println("Minimum execution time: "
                    + run.minExecutionTime + " ms");
            System.out.println("Maximum execution time: "
                    + run.maxExecutionTime + " ms");
        } else {
            System.out.println("Execution times: N/A (no completed tasks)");
        }

        printVmStatistics(1, manager1, vm1Cpus, vm1Memory,
                run.vm1CompletedTasks, run.vm1ProcessingWork);
        printVmStatistics(2, manager2, vm2Cpus, vm2Memory,
                run.vm2CompletedTasks, run.vm2ProcessingWork);

        // Capture statistics before releasing the reservations.
        String result = csvRow(strategy, run.placed, run.rejected,
                run.removed, run.skippedRemovals, run.containers.size(),
                run.completedTasks, run.skippedUsageSamples,
                run.totalProcessingWork,
                csvPercent(run.placed, (long) run.placed + run.rejected),
                csvPercent(run.completedTasks, samples.size()),
                run.completedTasks > 0
                        ? (double) run.totalExecutionTime / run.completedTasks : "",
                run.completedTasks > 0 ? run.minExecutionTime : "",
                run.completedTasks > 0 ? run.maxExecutionTime : "",
                manager1.getContainers().size(), vm1Cpus,
                vm1Cpus - manager1.getAvailableCpus(), vm1Memory,
                vm1Memory - manager1.getAvailableMemory(),
                run.vm1CompletedTasks, run.vm1ProcessingWork,
                manager2.getContainers().size(), vm2Cpus,
                vm2Cpus - manager2.getAvailableCpus(), vm2Memory,
                vm2Memory - manager2.getAvailableMemory(),
                run.vm2CompletedTasks, run.vm2ProcessingWork);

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
        return result;
    }

    // All values are numbers or fixed strategy labels (no CSV escaping needed).
    private static String csvRow(Object... values) {
        StringJoiner row = new StringJoiner(",");
        for (Object value : values) {
            row.add(String.valueOf(value));
        }
        return row.toString();
    }

    // Numeric percentages for CSV; leave undefined values empty.
    private static String csvPercent(double value, double total) {
        return total > 0
                ? String.format(Locale.ROOT, "%.2f", 100.0 * value / total)
                : "";
    }

    // Format a percentage without dividing by zero.
    private static String percent(double value, double total) {
        return total > 0
                ? String.format(Locale.ROOT, "%.2f%%", 100.0 * value / total)
                : "N/A";
    }

    // Report final reservations and accumulated completed workload per VM.
    private static void printVmStatistics(
            int vmNumber, ContainerManager manager,
            double totalCpus, long totalMemory,
            int completedTasks, long processingWork) {

        double usedCpus = totalCpus - manager.getAvailableCpus();
        long usedMemory = totalMemory - manager.getAvailableMemory();
        double gib = 1024.0 * 1024 * 1024;

        System.out.println("\nVM " + vmNumber + " statistics:");
        System.out.println("Remaining containers: "
                + manager.getContainers().size());
        System.out.printf(Locale.ROOT,
                "Reserved CPUs: %.2f / %.2f (%s)%n",
                usedCpus, totalCpus, percent(usedCpus, totalCpus));
        System.out.printf(Locale.ROOT,
                "Reserved memory: %.2f / %.2f GiB (%s)%n",
                usedMemory / gib, totalMemory / gib,
                percent(usedMemory, totalMemory));
        System.out.println("Completed workload tasks: " + completedTasks);
        System.out.println("Total processing work: " + processingWork);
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
        private int completedTasks = 0;
        private int skippedUsageSamples = 0;
        private long totalProcessingWork = 0;
        private long totalExecutionTime = 0;
        private long minExecutionTime = Long.MAX_VALUE;
        private long maxExecutionTime = 0;
        private int vm1CompletedTasks = 0;
        private int vm2CompletedTasks = 0;
        private long vm1ProcessingWork = 0;
        private long vm2ProcessingWork = 0;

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

            log(
                    event.type + " " + event.containerId
                            + " at: " + time);

            if (event.type == EventType.CREATE) {
                createContainer(event);
            } else {
                removeContainer(event.containerId);
            }
        }

        /**
         * Executes processing work based on real CPU usage.
         */
        public void handleUsage(UsageSample sample) {

            Container container =
                    containers.get(sample.containerId);

            ContainerManager owner =
                    owners.get(sample.containerId);

            // Skip containers that were not successfully placed.
            if (container == null
                    || owner == null
                    || container.getState() != Container.State.RUNNING) {

                skippedUsageSamples++;

                log(
                        "Usage skipped: " + sample.containerId);

                return;
            }

            double requestedCpus =
                    container.getAllocation()
                            .getRequested()
                            .getRequiredCPUs();

            // Each simulated CPU has processing power 1.
            final long instructions =
                    sample.getInstructions(requestedCpus, 1.0);

            if (instructions <= 0) {
                return;
            }

            final long startTime = Timed.getFireCount();

            log(
                    "Workload started: "
                            + sample.containerId
                            + " at: "
                            + (startTime - traceStart));

            log(
                    "CPU usage: " + sample.cpuPercent + "%");

            log(
                    "Instructions: " + instructions);

            owner.submitTask(
                    container,
                    instructions,
                    new ConsumptionEventAdapter() {

                        @Override
                        public void conComplete() {

                            completedTasks++;

                            totalProcessingWork += instructions;

                            long executionTime = Timed.getFireCount() - startTime;
                            totalExecutionTime += executionTime;
                            minExecutionTime = Math.min(minExecutionTime, executionTime);
                            maxExecutionTime = Math.max(maxExecutionTime, executionTime);

                            if (owner == manager1) {
                                vm1CompletedTasks++;
                                vm1ProcessingWork += instructions;
                            } else {
                                vm2CompletedTasks++;
                                vm2ProcessingWork += instructions;
                            }

                            log(
                                    "Workload completed: "
                                            + sample.containerId);

                            log(
                                    "Execution time: "
                                            + executionTime);
                        }
                    });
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

                log(event.containerId + ": No available VM");

                return;
            }

            Container container = selected.createContainer(
                    image, resources, event.cpuRequest);

            selected.startContainer(container);

            containers.put(event.containerId, container);
            owners.put(event.containerId, selected);

            placed++;

            int vmNumber = selected == manager1 ? 1 : 2;

            log(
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

                log(
                        containerId + ": REMOVE skipped");

                return;
            }

            owner.destroyContainer(container);

            removed++;

            log(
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
