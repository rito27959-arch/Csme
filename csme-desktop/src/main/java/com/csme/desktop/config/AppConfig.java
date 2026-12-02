package com.csme.desktop.config;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;

/**
 * Configuration du poste client.
 *
 * <p>Par défaut, CSME ERP fonctionne en <b>mode local</b> : le serveur et la base tournent dans l'application,
 * sur cet ordinateur. Pour se connecter plutôt à un serveur partagé, on indique son adresse, lue dans l'ordre :</p>
 * <ol>
 *   <li>propriété système {@code -Dcsme.server.url=…}</li>
 *   <li>variable d'environnement {@code CSME_SERVER_URL}</li>
 *   <li>fichier {@code %APPDATA%\CSME ERP\config.properties} (clé {@code server.url})</li>
 * </ol>
 * HTTPS est exigé pour toute adresse distante.
 */
public record AppConfig(URI serverUrl, String version, boolean local) {

    /** Serveur partagé configuré, s'il y en a un ; sinon l'application démarre en mode local. */
    public static Optional<URI> configuredServer() {
        String url = firstNonBlank(
                System.getProperty("csme.server.url"),
                System.getenv("CSME_SERVER_URL"),
                fromFile());
        if (url == null) {
            return Optional.empty();
        }
        URI uri = URI.create(url.strip().replaceAll("/+$", ""));
        requireSecure(uri);
        return Optional.of(uri);
    }

    public static AppConfig remote(URI server) {
        return new AppConfig(server, currentVersion(), false);
    }

    public static AppConfig local(URI server) {
        return new AppConfig(server, currentVersion(), true);
    }

    /** Dossier des données locales (base, journaux) : %LOCALAPPDATA%\CSME ERP. */
    public static Path localDataDirectory() {
        String local = System.getenv("LOCALAPPDATA");
        Path base = local != null ? Path.of(local) : Path.of(System.getProperty("user.home"), ".local", "share");
        return base.resolve("CSME ERP");
    }

    /** Libellé de l'emplacement des données, pour l'interface. */
    public String locationLabel() {
        return local ? "Données sur cet ordinateur" : "Serveur : " + serverUrl;
    }

    private static String currentVersion() {
        String version = AppConfig.class.getPackage().getImplementationVersion();
        return version == null ? "dev" : version;
    }

    static void requireSecure(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        boolean local = host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1") || host.equals("[::1]");
        if (!scheme.equals("https") && !(scheme.equals("http") && local)) {
            throw new IllegalStateException("L'adresse du serveur doit utiliser HTTPS : " + uri);
        }
    }

    public static Path configDirectory() {
        String appData = System.getenv("APPDATA");
        Path base = appData != null ? Path.of(appData) : Path.of(System.getProperty("user.home"), ".config");
        return base.resolve("CSME ERP");
    }

    private static String fromFile() {
        Path file = configDirectory().resolve("config.properties");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
            return properties.getProperty("server.url");
        } catch (IOException e) {
            return null;
        }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }
}
