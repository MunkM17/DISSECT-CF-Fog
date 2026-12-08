package hu.u_szeged.inf.fog.simulator.container;
import java.util.HashMap;
import java.util.Map;
import hu.mta.sztaki.lpds.cloud.simulator.io.NetworkNode.NetworkException;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.resourcemodel.ResourceConsumption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import hu.mta.sztaki.lpds.cloud.simulator.io.Repository;
import hu.mta.sztaki.lpds.cloud.simulator.io.StorageObject;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.resourcemodel.ConsumptionEventAdapter;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.VirtualMachine;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.constraints.ResourceConstraints;

/**
 * Manages containers and their resource allocations inside a virtual machine.
 */
public class ContainerManager {

    /**
     * Virtual machine hosting the managed containers.
     */
    private final VirtualMachine host;
    /**
     * Startup tasks currently running on the virtual machine.
     */
    private final Map<Container, ResourceConsumption> startupTasks =
            new HashMap<>();

    // Stores the currently running application task of each container.
    private final Map<Container, ResourceConsumption> activeTasks =
            new HashMap<>();
    /**
     * Containers currently managed by this manager.
     */
    private final List<Container> containers = new ArrayList<>();

    /**
     * Number of CPU cores currently allocated to containers.
     */
    private double usedCpus = 0;

    /**
     * Total processing power currently allocated to containers.
     */
    private double usedProcessingPower = 0;

    /**
     * Memory currently allocated to containers.
     */
    private long usedMemory = 0;

    /**
     * Creates a container manager for a virtual machine.
     *
     * @param host virtual machine hosting the containers
     */
    public ContainerManager(final VirtualMachine host) {
        if (host == null) {
            throw new IllegalArgumentException(
                    "Container manager requires a host virtual machine");
        }

        if (host.getResourceAllocation() == null) {
            throw new IllegalStateException(
                    "Host virtual machine has no resource allocation");
        }

        this.host = host;
    }

    /**
     * Returns the host virtual machine.
     *
     * @return host virtual machine
     */
    public VirtualMachine getHost() {
        return host;
    }

    /**
     * Returns the currently managed containers.
     *
     * @return unmodifiable list of containers
     */
    public List<Container> getContainers() {
        return Collections.unmodifiableList(containers);
    }

    /**
     * Checks whether the requested resources fit into the host VM.
     *
     * @param resources requested container resources
     * @return true if the resources can be allocated
     */
    public boolean canAllocate(final ResourceConstraints resources) {
        validateResources(resources);

        ResourceConstraints hostResources =
                host.getResourceAllocation().allocated;

        if (resources.getRequiredProcessingPower()
                > hostResources.getRequiredProcessingPower()) {
            return false;
        }

        double freeCpus =
                hostResources.getRequiredCPUs() - usedCpus;

        double freeProcessingPower =
                hostResources.getTotalProcessingPower()
                        - usedProcessingPower;

        long freeMemory =
                hostResources.getRequiredMemory() - usedMemory;

        return resources.getRequiredCPUs() <= freeCpus
                && resources.getTotalProcessingPower()
                <= freeProcessingPower
                && resources.getRequiredMemory() <= freeMemory;
    }

    /**
     * Creates a new container and assigns resources to it.
     *
     * @param image container image
     * @param resources requested resources
     * @return newly created container
     */

    /**
     * Creates a container using the requested CPU count
     * as its CPU limit.
     *
     * @param image container image
     * @param resources requested resources
     * @return newly created container
     */
    public Container createContainer(final ContainerImage image,
                                     final ResourceConstraints resources) {

        if (image == null) {
            throw new IllegalArgumentException(
                    "Container image cannot be null");
        }

        validateResources(resources);

        return createContainer(
                image, resources, resources.getRequiredCPUs());
    }

    /**
     * Creates a new container with a separate CPU limit.
     *
     * @param image container image
     * @param resources requested resources
     * @param cpuLimit maximum CPU capacity
     * @return newly created container
     */
    public Container createContainer(final ContainerImage image,
                                     final ResourceConstraints resources,
                                     final double cpuLimit) {

        if (image == null) {
            throw new IllegalArgumentException(
                    "Container image cannot be null");
        }

        validateResources(resources);

        ContainerAllocation allocation =
                new ContainerAllocation(host, resources, cpuLimit);

        if (!canAllocate(resources)) {
            throw new IllegalStateException(
                    "Not enough resources on the host virtual machine");
        }

        Container container = new Container(image);
        container.setAllocation(allocation);

        containers.add(container);

        usedCpus += resources.getRequiredCPUs();
        usedProcessingPower += resources.getTotalProcessingPower();
        usedMemory += resources.getRequiredMemory();

        return container;
    }
    private void startStartupProcessing(final Container container) {
        if (host.getResourceAllocation() == null) {
            throw new IllegalStateException(
                    "Host virtual machine has no resource allocation");
        }

        double startupProcessing =
                container.getImage().getStartupProcessing();

        if (!Double.isFinite(startupProcessing)
                || startupProcessing < 0) {
            throw new IllegalArgumentException(
                    "Invalid startup processing requirement");
        }

        if (startupProcessing == 0) {
            container.setState(Container.State.RUNNING);
            return;
        }

        ResourceConstraints hostResources =
                host.getResourceAllocation().allocated;

        double processingLimit = Math.min(
                hostResources.getTotalProcessingPower(),
                container.getAllocation().getCpuLimit()
                        * hostResources.getRequiredProcessingPower());

        if (!Double.isFinite(processingLimit)
                || processingLimit <= 0) {
            throw new IllegalStateException(
                    "Invalid startup processing limit");
        }

        container.setState(Container.State.STARTING);

        ResourceConsumption task;

        try {
            task = host.newComputeTask(
                    startupProcessing,
                    processingLimit,
                    new ResourceConsumption.ConsumptionEvent() {

                        @Override
                        public void conComplete() {
                            startupTasks.remove(container);

                            if (containers.contains(container)
                                    && container.getState()
                                    == Container.State.STARTING) {
                                container.setState(Container.State.RUNNING);
                            }
                        }

                        @Override
                        public void conCancelled(
                                final ResourceConsumption consumption) {

                            startupTasks.remove(container);

                            if (containers.contains(container)
                                    && container.getState()
                                    == Container.State.STARTING) {
                                container.setState(Container.State.STOPPED);
                            }
                        }
                    });
        } catch (NetworkException e) {
            container.setState(Container.State.CREATED);

            throw new IllegalStateException(
                    "Failed to start container on virtual machine", e);
        }


        if (task == null) {
            container.setState(Container.State.CREATED);

            throw new IllegalStateException(
                    "Host virtual machine cannot execute startup task");
        }

        startupTasks.put(container, task);
    }

    /**
     * Checks whether a container image is available in a repository.
     */
    private boolean hasImage(final Repository repository,
                             final ContainerImage image) {

        for (StorageObject object : repository.contents()) {
            if (object.id.equals(image.id)
                    && object.size == image.size) {
                return true;
            }
        }

        return false;
    }

    /**
     * Starts a container and downloads its image if necessary.
     *
     * @param container container to start
     * @param sourceRepo remote image repository
     * @param targetRepo local repository
     */
    public void startContainer(final Container container,
                               final Repository sourceRepo,
                               final Repository targetRepo) {

        if (container == null || !containers.contains(container)) {
            throw new IllegalArgumentException(
                    "Container is not managed by this manager");
        }

        if (container.getState() != Container.State.CREATED) {
            throw new IllegalStateException(
                    "Container is not in CREATED state");
        }

        if (sourceRepo == null || targetRepo == null) {
            throw new IllegalArgumentException(
                    "Repository cannot be null");
        }

        ContainerImage image = container.getImage();

        // Image already exists locally: skip the download.
        if (hasImage(targetRepo, image)) {
            startStartupProcessing(container);
            return;
        }

        // The source repository must contain the image.
        if (!hasImage(sourceRepo, image)) {
            throw new IllegalStateException(
                    "Container image not found in source repository");
        }

        if (host.getResourceAllocation() == null
                || host.getState() != VirtualMachine.State.RUNNING) {
            throw new IllegalStateException(
                    "Host virtual machine is not running");
        }

        // Image is missing locally: begin downloading.
        container.setState(Container.State.PULLING);

        try {
            sourceRepo.requestContentDelivery(
                    image.id,
                    targetRepo,
                    new ConsumptionEventAdapter() {

                        @Override
                        public void conComplete() {

                            // Do not start a destroyed container.
                            if (!containers.contains(container)
                                    || container.getState()
                                    != Container.State.PULLING) {
                                return;
                            }

                            // Verify that the image arrived.
                            if (!hasImage(targetRepo, image)) {
                                container.setState(Container.State.STOPPED);
                                return;
                            }

                            // Start the existing CPU startup simulation.
                            try {
                                startStartupProcessing(container);
                            } catch (RuntimeException e) {
                                container.setState(Container.State.STOPPED);
                                throw e;
                            }
                        }

                        @Override
                        public void conCancelled(
                                final ResourceConsumption consumption) {

                            if (containers.contains(container)
                                    && container.getState()
                                    == Container.State.PULLING) {
                                container.setState(Container.State.STOPPED);
                            }
                        }
                    });

        } catch (NetworkException | RuntimeException e) {
            if (container.getState() == Container.State.PULLING) {
                container.setState(Container.State.CREATED);
            }

            throw new IllegalStateException(
                    "Failed to download container image", e);
        }
    }

    /**
     * Executes an application task inside a running container.
     *
     * @param container container executing the task
     * @param instructions amount of processing work
     * @param listener task completion and cancellation events
     * @return created resource consumption
     */
    public ResourceConsumption submitTask(
            final Container container,
            final double instructions,
            final ResourceConsumption.ConsumptionEvent listener) {

        // Check whether the container belongs to this manager.
        if (container == null || !containers.contains(container)) {
            throw new IllegalArgumentException(
                    "Container is not managed by this manager");
        }

        // Only running containers can execute application tasks.
        if (container.getState() != Container.State.RUNNING) {
            throw new IllegalStateException(
                    "Container is not running");
        }

        // Check the processing workload.
        if (!Double.isFinite(instructions) || instructions <= 0) {
            throw new IllegalArgumentException(
                    "Invalid processing instructions");
        }

        if (listener == null) {
            throw new IllegalArgumentException(
                    "Task listener cannot be null");
        }

        // Only one application task per container for now.
        if (activeTasks.containsKey(container)) {
            throw new IllegalStateException(
                    "Container already has an active task");
        }

        if (host.getResourceAllocation() == null
                || host.getState() != VirtualMachine.State.RUNNING) {
            throw new IllegalStateException(
                    "Host virtual machine is not running");
        }

        // Calculate the container processing limit.
        ResourceConstraints hostResources =
                host.getResourceAllocation().allocated;

        double processingLimit = Math.min(
                hostResources.getTotalProcessingPower(),
                container.getAllocation().getCpuLimit()
                        * hostResources.getRequiredProcessingPower());

        if (!Double.isFinite(processingLimit)
                || processingLimit <= 0) {
            throw new IllegalStateException(
                    "Invalid task processing limit");
        }

        ResourceConsumption task;

        try {
            // Execute the task on the existing virtual machine.
            task = host.newComputeTask(
                    instructions,
                    processingLimit,
                    new ResourceConsumption.ConsumptionEvent() {

                        @Override
                        public void conComplete() {
                            activeTasks.remove(container);
                            listener.conComplete();
                        }

                        @Override
                        public void conCancelled(
                                final ResourceConsumption consumption) {
                            activeTasks.remove(container);
                            listener.conCancelled(consumption);
                        }
                    });

        } catch (NetworkException e) {
            throw new IllegalStateException(
                    "Failed to create application task", e);
        }

        if (task == null) {
            throw new IllegalStateException(
                    "Host virtual machine cannot execute application task");
        }

        activeTasks.put(container, task);

        return task;
    }


    /**
     * Starts a managed container by executing its startup
     * processing on the host virtual machine.
     *
     * Assumes the container image is already available.
     *
     * @param container container to start
     */
    public void startContainer(final Container container) {

        if (container == null || !containers.contains(container)) {
            throw new IllegalArgumentException(
                    "Container is not managed by this manager");
        }

        if (container.getState() != Container.State.CREATED) {
            throw new IllegalStateException(
                    "Container is not in CREATED state");
        }

        startStartupProcessing(container);



    }


    /**
     * Destroys a managed container and releases its resources.
     *
     * @param container container to destroy
     */
    public void destroyContainer(final Container container) {
        if (container == null || !containers.contains(container)) {
            throw new IllegalArgumentException(
                    "Container is not managed by this manager");
        }
        ResourceConsumption startupTask = startupTasks.remove(container);

        if (startupTask != null) {
            startupTask.cancel();
        }
        // Cancel the active application task before destroying the container.
        ResourceConsumption activeTask = activeTasks.remove(container);

        if (activeTask != null) {
            activeTask.cancel();
        }

        ResourceConstraints resources =
                container.getAllocation().getRequested();

        usedCpus -= resources.getRequiredCPUs();
        usedProcessingPower -= resources.getTotalProcessingPower();
        usedMemory -= resources.getRequiredMemory();

        container.releaseAllocation();
        container.setState(Container.State.DESTROYED);

        containers.remove(container);
    }


    /**
     * Validates a container resource request.
     *
     * @param resources resources to validate
     */
    private void validateResources(final ResourceConstraints resources) {
        if (resources == null) {
            throw new IllegalArgumentException(
                    "Container resources cannot be null");
        }

        if (resources.getRequiredCPUs() <= 0) {
            throw new IllegalArgumentException(
                    "Container CPU allocation must be positive");
        }

        if (resources.getRequiredProcessingPower() <= 0) {
            throw new IllegalArgumentException(
                    "Container processing power must be positive");
        }

        if (resources.getRequiredMemory() < 0) {
            throw new IllegalArgumentException(
                    "Container memory allocation cannot be negative");
        }
    }
    /**
     * Returns the available CPU capacity of the host VM.
     */
    public double getAvailableCpus() {

        if (host.getResourceAllocation() == null) {
            return 0;
        }

        return host.getResourceAllocation().allocated
                .getRequiredCPUs() - usedCpus;
    }
    /**
     * Returns the available memory of the host VM.
     */
    public long getAvailableMemory() {

        if (host.getResourceAllocation() == null) {
            return 0;
        }

        return host.getResourceAllocation().allocated
                .getRequiredMemory() - usedMemory;
    }
    /**
     * Returns the available processing capacity.
     */
    public double getAvailableProcessingPower() {

        if (host.getResourceAllocation() == null) {
            return 0;
        }

        return host.getResourceAllocation().allocated
                .getTotalProcessingPower() - usedProcessingPower;
    }
    /**
     * Checks whether a new container can be placed on this VM.
     */
    public boolean canPlace(final ResourceConstraints resources) {

        validateResources(resources);

        if (host.getState() != VirtualMachine.State.RUNNING
                || host.getResourceAllocation() == null) {
            return false;
        }

        return canAllocate(resources);
    }
}