package com.csme.desktop;

import com.csme.desktop.api.ApiClient;
import com.csme.desktop.api.CsmeApi;
import com.csme.desktop.config.AppConfig;
import com.csme.desktop.local.LocalServer;
import com.csme.desktop.session.Session;
import com.csme.desktop.ui.common.Async;
import com.csme.desktop.ui.common.Fonts;
import com.csme.desktop.ui.common.ThemeService;
import com.csme.desktop.ui.login.LoginView;
import com.csme.desktop.ui.login.LoginViewModel;
import com.csme.desktop.ui.setup.SetupView;
import com.csme.desktop.ui.shell.MainShell;
import com.csme.desktop.ui.startup.StartupView;
import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

/**
 * Application JavaFX.
 *
 * <p>Démarrage : écran de lancement → (mode local) base et serveur démarrés sur cet ordinateur →
 * assistant de premier lancement si rien n'est encore configuré, sinon écran de connexion → fenêtre principale.</p>
 */
public class CsmeDesktopApp extends Application {

    private final StackPane root = new StackPane();
    private ThemeService theme;
    private AppContext ctx;
    private MainShell shell;
    private volatile LocalServer localServer;

    @Override
    public void start(Stage stage) {
        Fonts.load();
        theme = new ThemeService();
        Scene scene = new Scene(root, 1360, 860);
        scene.getStylesheets().add(Objects.requireNonNull(
                CsmeDesktopApp.class.getResource("/com/csme/desktop/csme.css")).toExternalForm());
        stage.setScene(scene);
        stage.setTitle("CSME ERP");
        stage.setMinWidth(1024);
        stage.setMinHeight(680);
        stage.show();
        boot();
    }

    private void boot() {
        StartupView startup = new StartupView();
        root.getChildren().setAll(startup.view());
        Optional<URI> remote;
        try {
            remote = AppConfig.configuredServer();
        } catch (RuntimeException e) {
            startup.showError("Adresse du serveur invalide", e.getMessage(), null, this::boot);
            return;
        }
        if (remote.isPresent()) {
            connect(AppConfig.remote(remote.get()));
            return;
        }
        Path home = AppConfig.localDataDirectory();
        Thread starter = new Thread(() -> {
            try {
                LocalServer server = LocalServer.start(home, msg -> Platform.runLater(() -> startup.setMessage(msg)));
                localServer = server;
                Platform.runLater(() -> connect(AppConfig.local(server.url())));
            } catch (Exception e) {
                Platform.runLater(() -> startup.showError("CSME ERP n'a pas pu démarrer",
                        "La base de données locale ne s'est pas ouverte : " + rootMessage(e)
                                + "\nSi le problème persiste, redémarrez l'ordinateur puis relancez CSME ERP.",
                        home.resolve("logs"), this::boot));
            }
        }, "csme-local-start");
        starter.setDaemon(true);
        starter.start();
    }

    private void connect(AppConfig config) {
        Session session = new Session();
        ctx = new AppContext(config, session, new CsmeApi(new ApiClient(config.serverUrl(), session, config.version())), theme);
        session.setOnExpired(this::showLogin);
        Async.run(() -> ctx.api().setupStatus().needsSetup(),
                needsSetup -> {
                    if (needsSetup) {
                        showSetup();
                    } else {
                        showLogin(null);
                    }
                },
                error -> showLogin(null)); // serveur distant ancien ou injoignable : l'écran de connexion l'expliquera
    }

    private void showSetup() {
        root.getChildren().setAll(new SetupView(ctx, this::showShell).view());
    }

    private void showLogin(String notice) {
        if (shell != null) {
            shell.dispose();
            shell = null;
        }
        LoginView login = new LoginView(ctx, new LoginViewModel(ctx), this::showShell, notice);
        root.getChildren().setAll(login.view());
    }

    private void showShell() {
        shell = new MainShell(ctx, () -> showLogin(null));
        root.getChildren().setAll(shell.view());
    }

    @Override
    public void stop() {
        if (shell != null) {
            shell.dispose();
        }
        Async.shutdown();
        LocalServer server = localServer;
        if (server != null) {
            server.close();
        }
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }
}
