package com.elsaidi.TalebSaidi.common.testsupport;

import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Provides a real PostgreSQL 18 database for integration testing.
 * <ul>
 *   <li>Starts a single shared PostgreSQL 18 cluster per JVM (Testcontainers {@code postgres:18-alpine}
 *       when Docker is running, or an isolated local PostgreSQL 18 cluster in {@code target/pg18-test-*}).</li>
 *   <li>Each {@link #start()} call provisions a brand-new isolated database ({@code CREATE DATABASE}) in ~15ms
 *       and drops it on {@link #close()}.</li>
 * </ul>
 * Never uses H2 or in-memory emulators.
 */
public final class Postgres18TestServer implements AutoCloseable {

    private static final Path WINDOWS_PG18_BIN = Path.of("C:\\Program Files\\PostgreSQL\\18\\bin");
    private static volatile Boolean cachedDockerAvailable;
    private static SharedCluster sharedCluster;

    private final String adminJdbcUrl;
    private final String dbName;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private boolean closed = false;

    private Postgres18TestServer(String adminJdbcUrl, String dbName, String jdbcUrl, String username, String password) {
        this.adminJdbcUrl = adminJdbcUrl;
        this.dbName = dbName;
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

    public static synchronized Postgres18TestServer start() {
        if (sharedCluster == null) {
            sharedCluster = startSharedCluster();
        }
        String dbName = "taleb_test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection conn = DriverManager.getConnection(
                sharedCluster.adminJdbcUrl, sharedCluster.username, sharedCluster.password);
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE DATABASE " + dbName);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create isolated test database " + dbName, e);
        }

        String dbJdbcUrl = sharedCluster.baseUrlPrefix + dbName;
        return new Postgres18TestServer(
                sharedCluster.adminJdbcUrl,
                dbName,
                dbJdbcUrl,
                sharedCluster.username,
                sharedCluster.password
        );
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    public String getDbName() {
        return dbName;
    }

    public String getHost() {
        String sub = jdbcUrl.substring("jdbc:postgresql://".length());
        int slash = sub.indexOf('/');
        String hostPort = sub.substring(0, slash);
        int colon = hostPort.indexOf(':');
        return colon >= 0 ? hostPort.substring(0, colon) : hostPort;
    }

    public int getPort() {
        String sub = jdbcUrl.substring("jdbc:postgresql://".length());
        int slash = sub.indexOf('/');
        String hostPort = sub.substring(0, slash);
        int colon = hostPort.indexOf(':');
        return colon >= 0 ? Integer.parseInt(hostPort.substring(colon + 1)) : 5432;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public void createDatabase(String name) {
        try (Connection conn = DriverManager.getConnection(adminJdbcUrl, username, password);
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE DATABASE " + name);
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to create database " + name, e);
        }
    }

    public void dropDatabase(String name) {
        try (Connection conn = DriverManager.getConnection(adminJdbcUrl, username, password);
             Statement stmt = conn.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
        } catch (Exception ignored) {
        }
    }

    public String getJdbcUrlFor(String name) {
        return jdbcUrl.substring(0, jdbcUrl.lastIndexOf('/') + 1) + name;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        try (Connection conn = DriverManager.getConnection(adminJdbcUrl, username, password);
             Statement stmt = conn.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("resource")
    private static SharedCluster startSharedCluster() {
        if (isDockerAvailable()) {
            PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:18-alpine")
                    .withDatabaseName("postgres")
                    .withUsername("postgres")
                    .withPassword("postgres");
            pg.start();
            String adminUrl = pg.getJdbcUrl();
            String prefix = adminUrl.substring(0, adminUrl.lastIndexOf('/') + 1);
            SharedCluster cluster = new SharedCluster(pg, null, null, adminUrl, prefix, pg.getUsername(), pg.getPassword());
            Runtime.getRuntime().addShutdownHook(new Thread(cluster::shutdown));
            return cluster;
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

            String prefix = "jdbc:postgresql://localhost:" + port + "/";
            String adminUrl = prefix + "postgres";
            SharedCluster cluster = new SharedCluster(null, dataDir, binDir, adminUrl, prefix, "postgres", "");
            Runtime.getRuntime().addShutdownHook(new Thread(cluster::shutdown));
            return cluster;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to start shared PostgreSQL 18 test cluster", e);
        }
    }

    private static final class SharedCluster {
        private final PostgreSQLContainer<?> container;
        private final Path ephemeralDataDir;
        private final Path pgBinDir;
        private final String adminJdbcUrl;
        private final String baseUrlPrefix;
        private final String username;
        private final String password;

        private SharedCluster(
                PostgreSQLContainer<?> container,
                Path ephemeralDataDir,
                Path pgBinDir,
                String adminJdbcUrl,
                String baseUrlPrefix,
                String username,
                String password) {
            this.container = container;
            this.ephemeralDataDir = ephemeralDataDir;
            this.pgBinDir = pgBinDir;
            this.adminJdbcUrl = adminJdbcUrl;
            this.baseUrlPrefix = baseUrlPrefix;
            this.username = username;
            this.password = password;
        }

        private void shutdown() {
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
    }

    private static int findFreePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }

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
