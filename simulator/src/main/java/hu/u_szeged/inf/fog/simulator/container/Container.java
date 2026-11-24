
package hu.u_szeged.inf.fog.simulator.container;

/**
 * Represents a container in the DISSECT-CF-Fog simulator.
 *
 * A container is created from a ContainerImage.
 * Resource management and execution are handled by the container manager.
 */
public class Container {

    /**
     * Possible lifecycle states of a container.
     */
    public enum State {
        CREATED,
        PULLING,
        STARTING,
        RUNNING,
        STOPPED,
        DESTROYED
    }

    /**
     * Image used by this container.
     */
    private final ContainerImage image;

    /**
     * Resource allocation assigned to the container.
     */
    private ContainerAllocation allocation = null;

    /**
     * Current lifecycle state.
     */
    private State state = State.CREATED;

    /**
     * Creates a new container from the given image.
     *
     * @param image container image
     */
    public Container(final ContainerImage image) {
        if (image == null) {
            throw new IllegalStateException(
                    "Cannot create a container without a container image");
        }

        this.image = image;
    }

    /**
     * Returns the container image.
     */
    public ContainerImage getImage() {
        return image;
    }

    /**
     * Returns the current lifecycle state.
     */
    public State getState() {
        return state;
    }

    /**
     * Returns the current resource allocation.
     */
    public ContainerAllocation getAllocation() {
        return allocation;
    }

    /**
     * Assigns resources to the container.
     */
    void setAllocation(final ContainerAllocation newAllocation) {
        if (newAllocation == null) {
            throw new IllegalArgumentException(
                    "Container allocation cannot be null");
        }

        if (allocation != null) {
            throw new IllegalStateException(
                    "Container already has a resource allocation");
        }

        allocation = newAllocation;
    }

    /**
     * Releases the assigned resources.
     */
    void releaseAllocation() {
        allocation = null;
    }

    /**
     * Changes the lifecycle state of the container.
     */
    void setState(final State newState) {
        if (newState == null) {
            throw new IllegalArgumentException(
                    "Container state cannot be null");
        }

        state = newState;
    }

    @Override
    public String toString() {
        return "Container(image:"
                + image.id
                + " state:"
                + state
                + ")";
    }
}
