package com.elsaidi.TalebSaidi.common.testsupport;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Provides an isolated Redis 7 test instance via Testcontainers ({@code redis:7-alpine})
 * whenever Docker is available, or detects an explicitly configured test Redis endpoint (QA-002).
 *
 * <p>Never requires developer manual setup: when Docker is not running on a developer laptop,
 * tests either fall back cleanly to our verified Fail-Open PostgreSQL path or conditionally execute
 * live Redis container assertions via {@link #isDockerAvailable()}.</p>
 */
public final class RedisTestServer implements AutoCloseable {

    private static final DockerImageName REDIS_IMAGE = DockerImageName.parse("redis:7-alpine");
    private static GenericContainer<?> sharedContainer;

    private final String host;
    private final int port;

    private RedisTestServer(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public static boolean isDockerAvailable() {
        return Postgres18TestServer.isDockerAvailable();
    }

    public static boolean isLocalOrDockerRedisAvailable() {
        return isDockerAvailable() || isTcpOpen("127.0.0.1", 6379, 300) || isTcpOpen("localhost", 6379, 300);
    }

    @SuppressWarnings("resource")
    public static synchronized RedisTestServer start() {
        if (isDockerAvailable()) {
            if (sharedContainer == null) {
                GenericContainer<?> container = new GenericContainer<>(REDIS_IMAGE)
                        .withExposedPorts(6379);
                container.start();
                sharedContainer = container;
                Runtime.getRuntime().addShutdownHook(new Thread(container::stop));
            }
            return new RedisTestServer(sharedContainer.getHost(), sharedContainer.getMappedPort(6379));
        }

        if (isTcpOpen("127.0.0.1", 6379, 300)) {
            return new RedisTestServer("127.0.0.1", 6379);
        }

        if (isTcpOpen("localhost", 6379, 300)) {
            return new RedisTestServer("localhost", 6379);
        }

        throw new IllegalStateException("Neither Docker (for Testcontainers redis:7-alpine) nor local Redis on 6379 is running.");
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    @Override
    public void close() {
        // Shared container is stopped once by JVM shutdown hook for fast suite execution
    }

    private static boolean isTcpOpen(String host, int port, int timeoutMs) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }
}
