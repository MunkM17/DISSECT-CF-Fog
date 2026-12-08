
package hu.u_szeged.inf.fog.simulator.container.trace;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Loads container lifecycle events from a CSV trace.
 */
public class ContainerEventTraceLoader {

    public enum EventType {
        CREATE,
        REMOVE
    }

    /**
     * Represents one container lifecycle event.
     */
    public static class ContainerEvent {

        public final long timestamp;
        public final String containerId;
        public final EventType type;
        public final double cpuRequest;
        public final long memoryRequest;

        public ContainerEvent(
                long timestamp,
                String containerId,
                EventType type,
                double cpuRequest,
                long memoryRequest) {

            this.timestamp = timestamp;
            this.containerId = containerId;
            this.type = type;
            this.cpuRequest = cpuRequest;
            this.memoryRequest = memoryRequest;
        }
    }

    /**
     * Reads and validates container events from a CSV resource.
     */
    public static List<ContainerEvent> load(String resourcePath)
            throws IOException {

        List<ContainerEvent> events = new ArrayList<>();

        InputStream stream =
                ContainerEventTraceLoader.class
                        .getResourceAsStream(resourcePath);

        if (stream == null) {
            throw new IOException(
                    "Trace file not found: " + resourcePath);
        }

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        stream, StandardCharsets.UTF_8))) {

            String header = reader.readLine();

            if (header == null || !header.replace("\uFEFF", "")
                    .trim().equals(
                            "timestamp,container_id,event,cpu_request,memory_request")) {

                throw new IOException("Invalid CSV header");
            }

            String line;
            int lineNumber = 1;

            while ((line = reader.readLine()) != null) {

                lineNumber++;

                if (line.trim().isEmpty()) {
                    continue;
                }

                String[] values = line.split(",", -1);

                if (values.length != 5) {
                    throw new IOException(
                            "Invalid CSV line: " + lineNumber);
                }

                try {
                    long timestamp =
                            Long.parseLong(values[0].trim());

                    String containerId = values[1].trim();

                    EventType type =
                            EventType.valueOf(values[2].trim());

                    double cpuRequest =
                            Double.parseDouble(values[3].trim());

                    long memoryRequest =
                            Long.parseLong(values[4].trim());

                    if (timestamp < 0 || containerId.isEmpty()) {
                        throw new IOException(
                                "Invalid event at line: " + lineNumber);
                    }

                    if (type == EventType.CREATE
                            && (!Double.isFinite(cpuRequest)
                            || cpuRequest <= 0
                            || memoryRequest <= 0)) {

                        throw new IOException(
                                "Invalid container resources");
                    }

                    if (type == EventType.REMOVE
                            && (cpuRequest != 0
                            || memoryRequest != 0)) {

                        throw new IOException(
                                "REMOVE resources must be zero");
                    }

                    events.add(new ContainerEvent(
                            timestamp,
                            containerId,
                            type,
                            cpuRequest,
                            memoryRequest));

                } catch (IllegalArgumentException e) {
                    throw new IOException(
                            "Invalid CSV data at line: " + lineNumber, e);
                }
            }
        }

        // Sort events by timestamp.
        events.sort(Comparator.comparingLong(
                event -> event.timestamp));

        // Validate the lifecycle of each container.
        Set<String> activeIds = new HashSet<>();

        for (ContainerEvent event : events) {

            if (event.type == EventType.CREATE) {

                if (!activeIds.add(event.containerId)) {
                    throw new IOException(
                            "Duplicate CREATE: " + event.containerId);
                }

            } else {

                if (!activeIds.remove(event.containerId)) {
                    throw new IOException(
                            "REMOVE without CREATE: "
                                    + event.containerId);
                }
            }
        }

        return events;
    }
}
