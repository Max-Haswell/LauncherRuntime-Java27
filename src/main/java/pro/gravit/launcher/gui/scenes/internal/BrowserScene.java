package pro.gravit.launcher.gui.scenes.internal;

import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.web.WebView;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.impl.FxScene;

import java.net.URI;

public class BrowserScene extends FxScene {
    private TextField address;
    private Button browseButton;
    private StackPane stackPane;
    private WebView webView;
    public BrowserScene(JavaFXApplication application) {
        super("scenes/internal/browser/browser.fxml", application);
    }

    @Override
    public String getName() {
        return "browser";
    }

    @Override
    protected void doInit() {
        stackPane = LookupHelper.lookup(layout, "#content");
        webView = new WebView();
        stackPane.getChildren().add(webView);
        browseButton = LookupHelper.lookup(layout, "#browse");
        address = LookupHelper.lookup(layout, "#address");
        browseButton.setOnAction((e) -> loadAddress());
    }

    private void loadAddress() {
        try {
            URI uri = URI.create(address.getText().trim());
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null) {
                throw new IllegalArgumentException("Only valid HTTP and HTTPS URLs can be opened");
            }
            webView.getEngine().load(uri.toASCIIString());
        } catch (IllegalArgumentException error) {
            errorHandle(new IllegalArgumentException("Only a valid HTTP or HTTPS URL is allowed"));
        }
    }

    @Override
    public void reset() {

    }
}
