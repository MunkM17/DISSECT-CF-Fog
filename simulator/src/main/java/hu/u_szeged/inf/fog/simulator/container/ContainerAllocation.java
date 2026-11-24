
package hu.u_szeged.inf.fog.simulator.container;

import hu.mta.sztaki.lpds.cloud.simulator.iaas.VirtualMachine;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.constraints.ConstantConstraints;
import hu.mta.sztaki.lpds.cloud.simulator.iaas.constraints.ResourceConstraints;

/**
 * Represents the resource requirements of a container
 * running inside a virtual machine.
 */
public class ContainerAllocation {

    /**
     * Virtual machine hosting the container.
     */
    private final VirtualMachine host;

    /**
     * Resources requested by the container.
     */
    private final ResourceConstraints requested;

    /**
     * Maximum CPU capacity in virtual CPU units.
     */
    private final double cpuLimit;

    /**
     * Creates an allocation using the requested CPU count
     * as the CPU limit for backward compatibility.
     */
    ContainerAllocation(final VirtualMachine host,
                        final ResourceConstraints resources) {
        this(host, resources,
                resources == null ? 0 : resources.getRequiredCPUs());
    }

    /**
     * Creates a container resource allocation.
     *
     * @param host hosting virtual machine
     * @param resources requested resources
     * @param cpuLimit maximum CPU capacity
     */
    ContainerAllocation(final VirtualMachine host,
                        final ResourceConstraints resources,
                        final double cpuLimit) {

        if (host == null) {
            throw new IllegalArgumentException(
                    "Container allocation requires a host virtual machine");
        }

        if (resources == null) {
            throw new IllegalArgumentException(
                    "Container allocation requires resource constraints");
        }

        if (!Double.isFinite(resources.getRequiredCPUs())
                || resources.getRequiredCPUs() <= 0) {
            throw new IllegalArgumentException(
                    "Container CPU request must be positive");
        }

        if (!Double.isFinite(resources.getRequiredProcessingPower())
                || resources.getRequiredProcessingPower() <= 0) {
            throw new IllegalArgumentException(
                    "Container processing power must be positive");
        }

        if (resources.getRequiredMemory() < 0) {
            throw new IllegalArgumentException(
                    "Container memory request cannot be negative");
        }

        if (!Double.isFinite(cpuLimit)
                || cpuLimit < resources.getRequiredCPUs()) {
            throw new IllegalArgumentException(
                    "CPU limit must be at least the CPU request");
        }

        this.host = host;
        this.requested = new ConstantConstraints(resources);
        this.cpuLimit = cpuLimit;
    }

    /**
     * Returns the hosting virtual machine.
     */
    public VirtualMachine getHost() {
        return host;
    }

    /**
     * Returns the requested resources.
     */
    public ResourceConstraints getRequested() {
        return requested;
    }

    /**
     * Returns the CPU request in virtual CPU units.
     */
    public double getCpuRequest() {
        return requested.getRequiredCPUs();
    }

    /**
     * Returns the CPU limit in virtual CPU units.
     */
    public double getCpuLimit() {
        return cpuLimit;
    }

    /**
     * Returns the requested memory in bytes.
     */
    public long getMemoryRequest() {
        return requested.getRequiredMemory();
    }

    /**
     * Retained temporarily for compatibility with older code.
     */
    public ResourceConstraints getAllocated() {
        return requested;
    }

    @Override
    public String toString() {
        return "ContainerAllocation(requested:"
                + requested
                + " cpuLimit:"
                + cpuLimit
                + ")";
    }

}
