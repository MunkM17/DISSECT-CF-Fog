
package hu.u_szeged.inf.fog.simulator.demo.simple;

import java.io.IOException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import hu.mta.sztaki.lpds.cloud.simulator.DeferredEvent;
import hu.mta.sztaki.lpds.cloud.simulator.Timed;
import hu.mta.sztaki.lpds.cloud.simulator.energy.powermodelling.PowerState;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.PhysicalMachine;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.VirtualMachine;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.VMManager.VMManagementException;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.constraints.AlterableResourceConstraints;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.resourcemodel.ConsumptionEventAdapter;
import hu.mta.sztaki.lpds.cloud.simulator.io.NetworkNode;
import hu.mta.sztaki.lpds.cloud.simulator.io.Repository;
import hu.mta.sztaki.lpds.cloud.simulator.io.VirtualAppliance;
import hu.mta.sztaki.lpds.cloud.simulator.io.NetworkNode.NetworkException;
import hu.mta.sztaki.lpds.cloud.simulator.util.PowerTransitionGenerator;
import java.util.ArrayDeque;
import java.util.Queue;
import hu.u_szeged.inf.fog.simulator.container.Container;
import hu.u_szeged.inf.fog.simulator.container.ContainerImage;
import hu.u_szeged.inf.fog.simulator.container.ContainerManager;
import hu.u_szeged.inf.fog.simulator.container.trace.TraceLoader;
import hu.u_szeged.inf.fog.simulator.container.trace.TraceLoader.TraceTask;

/**
 * Simulates container application tasks loaded from a CSV trace.
 */
public class ContainerTraceExample {

    public static void main(String[] args)
            throws NetworkException, VMManagementException, IOException {

        // 1. Load workload trace
        List<TraceTask> tasks =
                TraceLoader.load("/traces/container_workload.csv");

        System.out.println("Loaded tasks: " + tasks.size());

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

        // 4. Create and start virtual machine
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

        // 5. Create and start container
        ContainerImage image = new ContainerImage(
                "container-image", 1024, 2000.0);

        ContainerManager manager = new ContainerManager(vm);

        AlterableResourceConstraints containerResources =
                new AlterableResourceConstraints(
                        1, 1, 536_870_912L);

        Container container = manager.createContainer(
                image, containerResources, 1.0);

        manager.startContainer(container);

        Timed.simulateUntilLastEvent();

        System.out.println(
                "Container state: " + container.getState());

        if (container.getState() != Container.State.RUNNING) {
            throw new IllegalStateException(
                    "Container did not start");
        }


        // 6. Schedule tasks from the trace using a FIFO queue.
        System.out.println("\n--- TRACE EXECUTION ---");

        final long traceStart = Timed.getFireCount();

        final TaskQueue taskQueue =
                new TaskQueue(manager, container, traceStart);

        for (final TraceTask task : tasks) {

            if (task.getArrivalTime() == 0) {
                taskQueue.addTask(task);

            } else {
                new DeferredEvent(task.getArrivalTime()) {

                    @Override
                    protected void eventAction() {
                        taskQueue.addTask(task);
                    }
                };
            }
        }

        // 7. Execute all scheduled tasks.
        Timed.simulateUntilLastEvent();

        System.out.println(
                "Completed tasks: "
                        + taskQueue.getCompletedCount()
                        + "/" + tasks.size());

        System.out.println(
                "Total waiting time: "
                        + taskQueue.getTotalWaitingTime());


        System.out.println(
                "Container after trace: " + container.getState());

        // 8. Destroy container
        manager.destroyContainer(container);

        System.out.println(
                "Container destroyed: " + container.getState());
    }

    /**
     * Starts one application task inside the container.
     */

    /**
     * Manages incoming application tasks using a FIFO queue.
     */
    private static class TaskQueue {

        private final Queue<TraceTask> waitingTasks =
                new ArrayDeque<>();

        private final ContainerManager manager;
        private final Container container;
        private final long traceStart;

        private boolean busy = false;
        private int completedCount = 0;
        private long totalWaitingTime = 0;

        /**
         * Creates the task queue for one container.
         */
        public TaskQueue(
                ContainerManager manager,
                Container container,
                long traceStart) {

            this.manager = manager;
            this.container = container;
            this.traceStart = traceStart;
        }

        /**
         * Adds an arriving task to the waiting queue.
         */
        public void addTask(TraceTask task) {

            long arrival = Timed.getFireCount() - traceStart;

            System.out.println(
                    "Task arrived: " + task.getTaskId()
                            + " at: " + arrival);

            waitingTasks.add(task);

            if (busy) {
                System.out.println(
                        "Task waiting: " + task.getTaskId());
            }

            startNextTask();
        }

        /**
         * Starts the next task if the container is free.
         */
        private void startNextTask() {

            if (busy || waitingTasks.isEmpty()) {
                return;
            }

            if (container.getState() != Container.State.RUNNING) {
                return;
            }

            final TraceTask task = waitingTasks.poll();

            final long startTime = Timed.getFireCount();

            final long waitingTime =
                    (startTime - traceStart)
                            - task.getArrivalTime();

            busy = true;

            manager.submitTask(
                    container,
                    task.getInstructions(),
                    new ConsumptionEventAdapter() {

                        @Override
                        public void conComplete() {

                            long endTime = Timed.getFireCount();

                            System.out.println(
                                    "Task completed: "
                                            + task.getTaskId()
                                            + " at: "
                                            + (endTime - traceStart));

                            System.out.println(
                                    "Execution time: "
                                            + (endTime - startTime));

                            completedCount++;
                            totalWaitingTime += waitingTime;

                            // The container is now free.
                            busy = false;

                            // Start the next waiting task.
                            startNextTask();
                        }

                        @Override
                        public void conCancelled(
                                hu.mta.sztaki.lpds.cloud.simulator
                                        .iaas.resourcemodel.ResourceConsumption
                                        consumption) {

                            System.out.println(
                                    "Task cancelled: "
                                            + task.getTaskId());

                            busy = false;
                        }
                    });

            System.out.println(
                    "Task started: " + task.getTaskId()
                            + " at: " + (startTime - traceStart));

            System.out.println(
                    "Waiting time: " + waitingTime);
        }

        /**
         * Returns the number of completed tasks.
         */
        public int getCompletedCount() {
            return completedCount;
        }

        /**
         * Returns the total waiting time.
         */
        public long getTotalWaitingTime() {
            return totalWaitingTime;
        }
    }

}
