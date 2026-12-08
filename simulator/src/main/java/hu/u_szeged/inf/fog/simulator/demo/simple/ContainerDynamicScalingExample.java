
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
import java.util.ArrayList;
import hu.u_szeged.inf.fog.simulator.container.Container;
import hu.u_szeged.inf.fog.simulator.container.ContainerImage;
import hu.u_szeged.inf.fog.simulator.container.ContainerManager;
import hu.u_szeged.inf.fog.simulator.container.trace.TraceLoader;
import hu.u_szeged.inf.fog.simulator.container.trace.TraceLoader.TraceTask;

/**
 * Simulates container application tasks loaded from a CSV trace.
 */
public class ContainerDynamicScalingExample {

    public static void main(String[] args)
            throws NetworkException, VMManagementException, IOException {

        // 1. Load workload trace
        List<TraceTask> tasks =
                TraceLoader.load("/traces/container_workload_dynamic.csv");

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


        // 5. Create the initial container.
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
                "Initial container state: " + container.getState());

        if (container.getState() != Container.State.RUNNING) {
            throw new IllegalStateException(
                    "Initial container did not start");
        }

        // 6. Initialize the autoscaling environment.
        System.out.println("\n--- AUTOSCALING TRACE ---");

        final long traceStart = Timed.getFireCount();

        final List<TaskQueue> queues = new ArrayList<>();

        queues.add(new TaskQueue(
                manager, container, traceStart));
        // Keep all queues for statistics, including removed containers.
        final List<TaskQueue> allQueues = new ArrayList<>(queues);

        // Schedule arriving tasks.
        for (final TraceTask task : tasks) {

            if (task.getArrivalTime() == 0) {

                assignTask(task, queues, allQueues, manager,
                        image, containerResources, traceStart);

            } else {

                new DeferredEvent(task.getArrivalTime()) {

                    @Override
                    protected void eventAction() {

                        assignTask(task, queues, allQueues, manager,
                                image, containerResources, traceStart);
                    }
                };
            }
        }

        // 7. Execute simulation events.
        Timed.simulateUntilLastEvent();

        int completed = 0;
        long totalWaitingTime = 0;

        for (TaskQueue queue : allQueues) {
            completed += queue.getCompletedCount();
            totalWaitingTime += queue.getTotalWaitingTime();
        }

        System.out.println("\n--- RESULTS ---");
        System.out.println(
                "Completed tasks: " + completed
                        + "/" + tasks.size());

        System.out.println(
                "Total waiting time: " + totalWaitingTime);

        System.out.println(
                "Total containers created: " + allQueues.size());

        System.out.println(
                "Remaining containers: " + queues.size());

        System.out.println(
                "Scale-up events: " + (allQueues.size() - 1));

        System.out.println(
                "Scale-down events: "
                        + (allQueues.size() - queues.size()));

        // 8. Destroy all containers.
        for (TaskQueue queue : queues) {

            manager.destroyContainer(queue.container);

            System.out.println(
                    "Container destroyed: "
                            + queue.container.getState());
        }
    }


    /**
     * Assigns a task to the least loaded container.
     */

    /**
     * Assigns tasks and creates new containers when needed.
     */
    private static void assignTask(
            TraceTask task,
            List<TaskQueue> queues,
            List<TaskQueue> allQueues,
            ContainerManager manager,
            ContainerImage image,
            AlterableResourceConstraints resources,
            long traceStart) {

        // Find the least loaded container.
        TaskQueue targetQueue = queues.get(0);

        for (TaskQueue queue : queues) {

            if (queue.getLoad() < targetQueue.getLoad()) {
                targetQueue = queue;
            }
        }

        // Scale up if all containers are busy.
        if (targetQueue.getLoad() > 0 && queues.size() < 2) {

            System.out.println(
                    "SCALE UP at: "
                            + (Timed.getFireCount() - traceStart));

            Container newContainer = manager.createContainer(
                    image, resources, 1.0);

            manager.startContainer(newContainer);

            TaskQueue newQueue = new TaskQueue(
                    manager, newContainer, traceStart);

// Enable scale-down for the additional container.
            newQueue.scalingQueues = queues;

            queues.add(newQueue);
            allQueues.add(newQueue);

            System.out.println(
                    "New container created: "
                            + queues.size());

            targetQueue = newQueue;
        }

        // Assign task to the selected container.
        System.out.println(
                "Assigned " + task.getTaskId()
                        + " to Container "
                        + (queues.indexOf(targetQueue) + 1));

        targetQueue.addTask(task);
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
        // Idle time required before removing a container.
        private static final long IDLE_TIMEOUT = 5000;

        // Active container queues used for scaling.
        private List<TaskQueue> scalingQueues;

        // Identifies the current idle period.
        private long idleVersion = 0;
        private final ContainerManager manager;
        private final Container container;
        private final long traceStart;

        private boolean busy = false;
        private boolean startupCheckScheduled = false;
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

        /**
         * Adds an arriving task to the waiting queue.
         */
        public void addTask(TraceTask task) {
            idleVersion++;

            long arrival = Timed.getFireCount() - traceStart;

            System.out.println(
                    "Task arrived: " + task.getTaskId()
                            + " at: " + arrival);

            waitingTasks.add(task);

            if (busy || container.getState()
                    != Container.State.RUNNING) {

                System.out.println(
                        "Task waiting: " + task.getTaskId());
            }

            if (container.getState() == Container.State.RUNNING) {

                startNextTask();

            } else {

                waitForStartup();
            }
        }

        /**
         * Waits until the container is ready to execute tasks.
         */
        private void waitForStartup() {

            if (container.getState() == Container.State.RUNNING) {

                System.out.println(
                        "New container ready at: "
                                + (Timed.getFireCount() - traceStart));

                startNextTask();
                return;
            }

            if (container.getState() != Container.State.STARTING
                    && container.getState() != Container.State.PULLING) {

                throw new IllegalStateException(
                        "Container startup failed");
            }

            if (startupCheckScheduled) {
                return;
            }

            startupCheckScheduled = true;

            new DeferredEvent(100) {

                @Override
                protected void eventAction() {

                    startupCheckScheduled = false;

                    waitForStartup();
                }
            };
        }

        /**
         * Removes an additional container after an idle period.
         */
        private void scheduleScaleDown() {

            // Keep the initial container and check current load.
            if (scalingQueues == null || getLoad() != 0) {
                return;
            }

            final long version = idleVersion;

            new DeferredEvent(IDLE_TIMEOUT) {

                @Override
                protected void eventAction() {

                    // A new task has arrived since scheduling.
                    if (idleVersion != version) {
                        return;
                    }

                    // Keep at least one container.
                    if (scalingQueues.size() <= 1) {
                        return;
                    }

                    // Check whether the container is still available.
                    if (!scalingQueues.contains(TaskQueue.this)) {
                        return;
                    }

                    // Remove only idle and running containers.
                    if (getLoad() == 0
                            && container.getState()
                            == Container.State.RUNNING) {

                        System.out.println(
                                "SCALE DOWN at: "
                                        + (Timed.getFireCount() - traceStart));

                        manager.destroyContainer(container);

                        scalingQueues.remove(TaskQueue.this);

                        System.out.println(
                                "Container removed: "
                                        + container.getState());

                        System.out.println(
                                "Remaining containers: "
                                        + scalingQueues.size());
                    }
                }
            };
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
                            // Schedule removal if the container remains idle.
                            scheduleScaleDown();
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
         * Returns the number of running and waiting tasks.
         */
        public int getLoad() {
            return waitingTasks.size() + (busy ? 1 : 0);
        }

        /**
         * Returns the total waiting time.
         */
        public long getTotalWaitingTime() {
            return totalWaitingTime;
        }
    }

}
