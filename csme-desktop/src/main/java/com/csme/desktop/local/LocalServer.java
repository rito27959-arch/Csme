package com.csme.desktop.local;

import com.csme.server.CsmeServerApplication;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;
import org.springframework.boot.Banner;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Mode local « tout-en-un » : une base PostgreSQL privée et le serveur CSME tournent dans l'application,
 * sur cet ordinateur uniquement (adresse 127.0.0.1). Rien à installer.
 *
 * <p>Sécurité :</p>
 * <ul>
 *   <li>la base n'écoute que sur la machine locale et exige un mot de passe (SCRAM-SHA-256) ;</li>
 *   <li>les mots de passe de la base et la clé de signature des sessions sont générés aléatoirement
 *       au premier lancement et conservés dans le profil de l'utilisateur Windows ;</li>
 *   <li>le serveur s'exécute avec le rôle restreint {@code csme_app} : l'isolation des entreprises par
 *       Row Level Security est la même qu'en hébergement.</li>
 * </ul>
 */
public final class LocalServer implements AutoCloseable {

    private static final String DATABASE = "csme";
    private static final String APP_ROLE = "csme_app";
    private static final int PREFERRED_DB_PORT = 54329;
    private static final int PREFERRED_API_PORT = 8642;

    private final EmbeddedPostgres postgres;
    private final ConfigurableApplicationContext server;
    private final URI url;

    private LocalServer(EmbeddedPostgres postgres, ConfigurableApplicationContext server, URI url) {
        this.postgres = postgres;
        this.server = server;
        this.url = url;
    }

    public URI url() {
        return url;
    }

    /** Port de la base locale (écoute sur 127.0.0.1 uniquement). */
    public int databasePort() {
        return postgres.getPort();
    }

    /** Démarre la base puis le serveur. {@code progress} reçoit des messages destinés à l'utilisateur. */
    public static LocalServer start(Path home, Consumer<String> progress) throws IOException, SQLException {
        Files.createDirectories(home);
        Secrets secrets = Secrets.loadOrCreate(home.resolve("secrets.properties"));
        Path data = home.resolve("database");
        Path binaries = home.resolve("runtime");
        Files.createDirectories(binaries);
        int dbPort = freePort(PREFERRED_DB_PORT);

        Path ready = home.resolve("database.ready");
        if (!Files.exists(ready)) {
            if (!opensWithPassword(data, binaries, dbPort, secrets)) {
                // Premier lancement, ou premier lancement interrompu avant la sécurisation : base vierge.
                progress.accept("Création de votre base de données…");
                deleteRecursively(data);
                prepareDataDirectory(data);
                initialise(data, binaries, dbPort, secrets);
            }
            Files.writeString(ready, java.time.Instant.now().toString());
        }

        progress.accept("Ouverture de la base de données…");
        EmbeddedPostgres postgres = builder(data, binaries, dbPort)
                .setDataDirectoryCustomizer(LocalServer::requirePasswords)
                .setConnectConfig("password", secrets.postgresPassword)
                .start();

        progress.accept("Démarrage de CSME ERP…");
        int apiPort = freePort(PREFERRED_API_PORT);
        ConfigurableApplicationContext server;
        try {
            server = new SpringApplicationBuilder(CsmeServerApplication.class)
                    .bannerMode(Banner.Mode.OFF)
                    .run(serverArguments(home, dbPort, apiPort, secrets));
        } catch (RuntimeException e) {
            postgres.close();
            throw e;
        }
        return new LocalServer(postgres, server, URI.create("http://127.0.0.1:" + apiPort));
    }

    @Override
    public void close() {
        try {
            server.close();
        } finally {
            try {
                postgres.close();
            } catch (IOException ignored) {
                // La base est de toute façon arrêtée par le crochet d'arrêt de la JVM.
            }
        }
    }

    // ------------------------------------------------------------------------------------ base

    private static EmbeddedPostgres.Builder builder(Path data, Path binaries, int port) {
        return EmbeddedPostgres.builder()
                .setDataDirectory(data)
                .setCleanDataDirectory(false)
                .setOverrideWorkingDirectory(binaries.toFile())
                .setPort(port)
                .setPGStartupWait(Duration.ofSeconds(60))
                .setServerConfig("listen_addresses", "localhost")
                .setServerConfig("password_encryption", "scram-sha-256")
                .setServerConfig("max_connections", "40");
    }

    /**
     * Premier lancement : la base vient d'être créée en accès libre (comportement d'initdb). On fixe aussitôt
     * le mot de passe du compte administrateur et on crée la base CSME, puis on l'arrête ; tous les démarrages
     * suivants exigent un mot de passe.
     */
    private static void initialise(Path data, Path binaries, int port, Secrets secrets) throws IOException, SQLException {
        try (EmbeddedPostgres bootstrap = builder(data, binaries, port).start();
             Connection c = bootstrap.getPostgresDatabase().getConnection();
             Statement s = c.createStatement()) {
            s.execute("alter role postgres password '" + secrets.postgresPassword + "'");
            s.execute("create database " + DATABASE + " encoding 'UTF8' template template0");
        }
    }

    /** Vrai si une base existe déjà et s'ouvre avec le mot de passe de l'installation (base complète, à conserver). */
    private static boolean opensWithPassword(Path data, Path binaries, int port, Secrets secrets) {
        if (!Files.exists(data.resolve("postgresql.conf"))) {
            return false;
        }
        try (EmbeddedPostgres pg = builder(data, binaries, port)
                .setDataDirectoryCustomizer(LocalServer::requirePasswords)
                .setConnectConfig("password", secrets.postgresPassword)
                .setPGStartupWait(Duration.ofSeconds(20))
                .start();
             Connection c = pg.getDatabase("postgres", DATABASE).getConnection()) {
            return c.isValid(5);
        } catch (IOException | SQLException | RuntimeException e) {
            return false;
        }
    }

    /** Remplace la configuration d'accès générée par initdb : connexions locales uniquement, mot de passe obligatoire. */
    private static void requirePasswords(java.io.File dataDirectory) {
        String hba = """
                # CSME ERP — accès réservé à cet ordinateur, mot de passe obligatoire.
                host    all    all    127.0.0.1/32    scram-sha-256
                host    all    all    ::1/128         scram-sha-256
                """;
        try {
            Files.writeString(dataDirectory.toPath().resolve("pg_hba.conf"), hba, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Impossible de sécuriser la base de données locale", e);
        }
    }

    // ------------------------------------------------------------------------------------ serveur

    private static String[] serverArguments(Path home, int dbPort, int apiPort, Secrets secrets) {
        String jdbc = "jdbc:postgresql://localhost:" + dbPort + "/" + DATABASE;
        List<String> args = new ArrayList<>(List.of(
                "--server.address=127.0.0.1",
                "--server.port=" + apiPort,
                "--spring.datasource.url=" + jdbc,
                "--spring.datasource.username=" + APP_ROLE,
                "--spring.datasource.password=" + secrets.appPassword,
                "--spring.datasource.hikari.maximum-pool-size=10",
                "--spring.flyway.url=" + jdbc,
                "--spring.flyway.user=postgres",
                "--spring.flyway.password=" + secrets.postgresPassword,
                "--spring.flyway.placeholders.app_role=" + APP_ROLE,
                "--spring.flyway.placeholders.app_role_password=" + secrets.appPassword,
                "--csme.security.jwt.secret=" + secrets.jwtSecret,
                "--csme.setup.enabled=true",
                "--csme.bootstrap.super-admin-email=",
                "--csme.bootstrap.super-admin-password=",
                "--csme.reporting.time-zone=" + java.time.ZoneId.systemDefault().getId(),
                "--logging.file.name=" + home.resolve("logs").resolve("csme-server.log"),
                "--logging.level.root=WARN",
                "--logging.level.com.csme=INFO"));
        return args.toArray(String[]::new);
    }

    /**
     * Sous Windows, lancé depuis un compte administrateur, initdb abandonne ses privilèges : il ne peut alors plus
     * modifier un dossier créé avec les droits d'administrateur. On accorde donc explicitement le contrôle total du
     * dossier à l'utilisateur courant (sans effet sur les systèmes qui ne gèrent pas les ACL Windows).
     */
    private static void prepareDataDirectory(Path data) throws IOException {
        Files.createDirectories(data);
        AclFileAttributeView view = Files.getFileAttributeView(data, AclFileAttributeView.class);
        if (view == null) {
            return;
        }
        UserPrincipal user = data.getFileSystem().getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
        AclEntry fullControl = AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW)
                .setPrincipal(user)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                .build();
        List<AclEntry> acl = new ArrayList<>(view.getAcl());
        acl.addFirst(fullControl);
        view.setAcl(acl);
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var paths = Files.walk(dir)) {
            for (Path p : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    private static int freePort(int preferred) throws IOException {
        try (ServerSocket socket = new ServerSocket(preferred, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException taken) {
            try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                return socket.getLocalPort();
            }
        }
    }

    // ------------------------------------------------------------------------------------ secrets

    /** Secrets de l'installation, générés une fois puis conservés dans le profil de l'utilisateur. */
    private record Secrets(String postgresPassword, String appPassword, String jwtSecret) {

        private static final String ALPHABET = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        private static final SecureRandom RANDOM = new SecureRandom();

        static Secrets loadOrCreate(Path file) throws IOException {
            Properties p = new Properties();
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    p.load(in);
                }
            }
            boolean changed = false;
            for (String key : List.of("db.admin.password", "db.app.password")) {
                if (p.getProperty(key, "").isBlank()) {
                    p.setProperty(key, random(32));
                    changed = true;
                }
            }
            if (p.getProperty("session.signing.key", "").isBlank()) {
                p.setProperty("session.signing.key", random(64));
                changed = true;
            }
            if (changed) {
                try (OutputStream out = Files.newOutputStream(file)) {
                    p.store(out, "CSME ERP - secrets de l'installation locale. Ne pas partager, ne pas modifier.");
                }
                restrictToOwner(file);
            }
            return new Secrets(p.getProperty("db.admin.password"), p.getProperty("db.app.password"),
                    p.getProperty("session.signing.key"));
        }

        private static String random(int length) {
            StringBuilder sb = new StringBuilder(length);
            for (int i = 0; i < length; i++) {
                sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
            return sb.toString();
        }

        /** Lecture et écriture réservées au propriétaire (sous Windows, le profil utilisateur l'est déjà). */
        private static void restrictToOwner(Path file) {
            java.io.File f = file.toFile();
            f.setReadable(false, false);
            f.setReadable(true, true);
            f.setWritable(false, false);
            f.setWritable(true, true);
        }

        @Override
        public String toString() {
            return "Secrets[***]";
        }
    }
}
