package com.elsaidi.TalebSaidi.common.testsupport;

import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Provides a real PostgreSQL 18 instance for integration testing.
 * <ul>
 *   <li>Prefers Testcontainers ({@code postgres:18-alpine}) when Docker daemon is running.</li>
 *   <li>Falls back to an isolated ephemeral PostgreSQL 18 cluster in {@code target/pg18-test-*}
 *       using local PostgreSQL 18 binaries ({@code initdb} / {@code pg_ctl}) when Docker is unavailable.</li>
 * </ul>
 * Never uses H2 or in-memory emulators.
 */
public final class Postgres18TestServer implements AutoCloseable {

    private static final Path WINDOWS_PG18_BIN = Path.of("C:\\Program Files\\PostgreSQL\\18\\bin");
    private static volatile Boolean cachedDockerAvailable;

    private final PostgreSQLContainer<?> container;
    private final Path ephemeralDataDir;
    private final Path pgBinDir;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private boolean closed = false;

    private Postgres18TestServer(
            PostgreSQLContainer<?> container,
            Path ephemeralDataDir,
            Path pgBinDir,
            String jdbcUrl,
            String username,
            String password) {
        this.container = container;
        this.ephemeralDataDir = ephemeralDataDir;
        this.pgBinDir = pgBinDir;
        this.jdbcUrl = jdbcUrl;
        this.username = username;
        this.password = password;
    }

    public static boolean isAvailable() {
        return findLocalPg18BinDir() != null || isDockerAvailable();
    }

    public static boolean isDockerAvailable() {
        Boolean cached = cachedDockerAvailable;
        if (cached != null) {
            return cached;
        }
        synchronized (Postgres18TestServer.class) {
            if (cachedDockerAvailable != null) {
                return cachedDockerAvailable;
            }
            boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
            if (isWindows && System.getenv("DOCKER_HOST") == null) {
                boolean pipeExists = new File("\\\\.\\pipe\\docker_engine").exists()
                        || new File("\\\\.\\pipe\\dockerDesktopLinuxEngine").exists();
                if (!pipeExists) {
                    cachedDockerAvailable = false;
                    return false;
                }
            }
            try {
                cachedDockerAvailable = DockerClientFactory.instance().isDockerAvailable();
            } catch (Throwable t) {
                cachedDockerAvailable = false;
            }
            return cachedDockerAvailable;
        }
    }

    public static Path findLocalPg18BinDir() {
        if (Files.isDirectory(WINDOWS_PG18_BIN)
                && Files.isExecutable(WINDOWS_PG18_BIN.resolve("initdb.exe"))
                && Files.isExecutable(WINDOWS_PG18_BIN.resolve("pg_ctl.exe"))) {
            return WINDOWS_PG18_BIN;
        }
        return null;
    }

    @SuppressWarnings("resource")
    public static Postgres18TestServer start() {
        if (isDockerAvailable()) {
            PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:18-alpine")
                    .withDatabaseName("taleb_saidi_test")
                    .withUsername("postgres")
                    .withPassword("postgres");
            pg.start();
            return new Postgres18TestServer(pg, null, null, pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
        }

        Path binDir = findLocalPg18BinDir();
        if (binDir == null) {
            throw new IllegalStateException("Neither Docker nor local PostgreSQL 18 binaries were found.");
        }

        try {
            int port = findFreePort();
            Path dataDir = Path.of("target", "pg18-test-" + port + "-" + UUID.randomUUID().toString().substring(0, 8))
                    .toAbsolutePath();

            runProcess(
                    binDir.resolve("initdb.exe").toString(),
                    "-D", dataDir.toString(),
                    "-U", "postgres",
                    "-A", "trust",
                    "--encoding=UTF8",
                    "--locale=C",
                    "--no-instructions"
            );

            runProcess(
                    binDir.resolve("pg_ctl.exe").toString(),
                    "-D", dataDir.toString(),
                    "-l", dataDir.resolve("pg.log").toString(),
                    "-o", "-p " + port,
                    "-w",
                    "start"
            );

            String url = "jdbc:postgresql://localhost:" + port + "/postgres";
            Postgres18TestServer server = new Postgres18TestServer(null, dataDir, binDir, url, "postgres", "");
            Runtime.getRuntime().addShutdownHook(new Thread(server::close));
            return server;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to start ephemeral PostgreSQL 18 test cluster", e);
        }
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;

        if (container != null) {
            container.stop();
        } else if (ephemeralDataDir != null && pgBinDir != null && Files.exists(ephemeralDataDir)) {
            try {
                runProcess(
                        pgBinDir.resolve("pg_ctl.exe").toString(),
                        "-D", ephemeralDataDir.toString(),
                        "-m", "immediate",
                        "-w",
                        "stop"
                );
            } catch (Exception ignored) {
            }
            deleteDirectoryQuietly(ephemeralDataDir);
        }
    }

    private static int findFreePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }

    /**
     * Redirects stdout/stderr to DISCARD so background daemon processes spawned by
     * {@code pg_ctl.exe start} on Windows do not hold pipe handles open and block EOF.
     */
    private static void runProcess(String... command) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process process = pb.start();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("Command timed out: " + String.join(" ", command));
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException("Command failed with exit code " + process.exitValue() + ": " + String.join(" ", command));
        }
    }

    private static void deleteDirectoryQuietly(Path dir) {
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder())
                    .map(Path::toFile)
                    .forEach(File::delete);
        } catch (IOException ignored) {
        }
    }
}
