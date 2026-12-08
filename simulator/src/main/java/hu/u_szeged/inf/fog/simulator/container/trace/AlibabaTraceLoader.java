
package hu.u_szeged.inf.fog.simulator.container.trace;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

import hu.u_szeged.inf.fog.simulator.container.trace
        .ContainerEventTraceLoader.ContainerEvent;

import hu.u_szeged.inf.fog.simulator.container.trace
        .ContainerEventTraceLoader.EventType;

/**
 * Loads real container creation events from Alibaba Trace 2017.
 */
public class AlibabaTraceLoader {
    // Stores the original timestamp and converted events.
    public static class LoadedTrace {

        private final long traceOrigin;
        private final List<ContainerEvent> events;

        public LoadedTrace(long traceOrigin,
                           List<ContainerEvent> events) {
            this.traceOrigin = traceOrigin;
            this.events = events;
        }

        public long traceOrigin() {
            return traceOrigin;
        }

        public List<ContainerEvent> events() {
            return events;
        }
    }

    /**
     * Loads a limited number of container creation events.
     *
     * @param path path of the original Alibaba CSV file
     * @param maxEvents maximum number of events
     * @param referenceMemory reference memory size in bytes
     * @return converted container lifecycle events
     */
    public static List<ContainerEvent> load(
            String path,
            int maxEvents,
            long referenceMemory) throws IOException {
        return loadWithOrigin(
                path, maxEvents, referenceMemory).events();
    }
    public static LoadedTrace loadWithOrigin(
            String path,
            int maxEvents,
            long referenceMemory) throws IOException {
        if (maxEvents <= 0 || referenceMemory <= 0) {
            throw new IllegalArgumentException(
                    "Invalid loader parameters");
        }


        List<ContainerEvent> events = new ArrayList<>();

        try (BufferedReader reader =
                     Files.newBufferedReader(Path.of(path))) {

            String line;

            while ((line = reader.readLine()) != null) {

                if (line.isBlank()) {
                    continue;
                }

                String[] values = line.split(",", -1);

                if (values.length != 8
                        && !(values.length == 9
                        && values[8].isEmpty())) {

                    throw new IOException("Invalid CSV record");
                }

                long timestamp = Long.parseLong(values[0]);

                // Skip containers existing before the trace.
                if (timestamp == 0) {
                    continue;
                }

                if (!values[1].equalsIgnoreCase("Create")) {
                    throw new IOException(
                            "Unsupported event: " + values[1]);
                }

                String containerId = values[2];

                double cpuRequest =
                        Double.parseDouble(values[4]);

                double normalizedMemory =
                        Double.parseDouble(values[5]);

                // Validate resource requirements.
                if (timestamp < 0
                        || containerId.isBlank()
                        || !Double.isFinite(cpuRequest)
                        || cpuRequest <= 0
                        || !Double.isFinite(normalizedMemory)
                        || normalizedMemory <= 0) {

                    throw new IOException("Invalid resource request");
                }

                // Convert normalized memory to bytes.
                long memoryRequest = Math.round(
                        normalizedMemory * referenceMemory);

                events.add(new ContainerEvent(
                        timestamp,
                        containerId,
                        EventType.CREATE,
                        cpuRequest,
                        memoryRequest));
            }
        }

        // Sort real events by timestamp.
        events.sort(Comparator.comparingLong(
                event -> event.timestamp));

        List<ContainerEvent> result = new ArrayList<>();

        if (events.isEmpty()) {
            return new LoadedTrace(0L, result);
        }

        long firstTimestamp = events.get(0).timestamp;

        Set<String> selectedIds = new HashSet<>();

        // Select and convert the requested subset.
        for (ContainerEvent event : events) {

            if (result.size() >= maxEvents) {
                break;
            }

            if (!selectedIds.add(event.containerId)) {
                throw new IOException(
                        "Duplicate container ID: "
                                + event.containerId);
            }

            // Convert relative seconds to simulation ticks.
            long relativeTime =
                    (event.timestamp - firstTimestamp) * 1000L;

            result.add(new ContainerEvent(
                    relativeTime,
                    event.containerId,
                    event.type,
                    event.cpuRequest,
                    event.memoryRequest));
        }

        return new LoadedTrace(firstTimestamp, result);
    }
}
