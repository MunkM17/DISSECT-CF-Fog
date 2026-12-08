
package hu.u_szeged.inf.fog.simulator.container;

import java.util.ArrayList;
import java.util.List;

import hu.mta.sztaki.lpds.cloud.simulator.iaas.constraints.ResourceConstraints;

/**
 * Selects a suitable virtual machine for container placement.
 */
public class ContainerScheduler {

    private final List<ContainerManager> managers =
            new ArrayList<>();

    /**
     * Registers a container manager as a placement target.
     */
    public void addManager(ContainerManager manager) {

        if (manager == null) {
            throw new IllegalArgumentException(
                    "Manager cannot be null");
        }

        if (!managers.contains(manager)) {
            managers.add(manager);
        }
    }

    /**
     * Selects the first manager with sufficient resources.
     */
    public ContainerManager selectManager(
            ResourceConstraints resources) {

        for (ContainerManager manager : managers) {

            if (manager.canPlace(resources)) {
                return manager;
            }
        }

        return null;
    }

    /**
     * Selects the VM with the smallest remaining CPU capacity
     * after placing the container.
     */
    public ContainerManager selectBestFitManager(
            ResourceConstraints resources) {

        ContainerManager bestManager = null;

        double minRemainingCpus = Double.POSITIVE_INFINITY;

        for (ContainerManager manager : managers) {

            if (!manager.canPlace(resources)) {
                continue;
            }

            double remainingCpus =
                    manager.getAvailableCpus()
                            - resources.getRequiredCPUs();

            if (remainingCpus < minRemainingCpus) {

                minRemainingCpus = remainingCpus;

                bestManager = manager;
            }
        }

        return bestManager;
    }

}
