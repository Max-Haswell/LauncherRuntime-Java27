package pro.gravit.launcher.gui.core.service;

import pro.gravit.launcher.base.ClientPermissions;
import pro.gravit.launcher.base.events.request.AuthRequestEvent;
import pro.gravit.launcher.base.events.request.ProfilesRequestEvent;
import pro.gravit.launcher.base.profiles.ClientProfile;
import pro.gravit.launcher.base.profiles.PlayerProfile;
import pro.gravit.launcher.base.request.Request;
import pro.gravit.launcher.base.request.auth.AuthRequest;
import pro.gravit.launcher.base.request.auth.password.AuthOAuthPassword;
import pro.gravit.launcher.base.request.update.ProfilesRequest;
import pro.gravit.launcher.base.request.websockets.OfflineRequestService;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.runtime.client.DirBridge;
import pro.gravit.utils.helper.SecurityHelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

public class OfflineService {
    private final JavaFXApplication application;

    public OfflineService(JavaFXApplication application) {
        this.application = application;
    }

    public boolean isAvailableOfflineMode() {
        if (application.guiModuleConfig.disableOfflineMode) {
            return false;
        }
        List<ClientProfile> profiles = application.runtimeSettings.profiles;
        return profiles != null && profiles.stream()
                .filter(java.util.Objects::nonNull)
                .anyMatch(profile -> isInstalledPath(profile.getDir())
                        && isInstalledPath(profile.getAssetDir()));
    }

    public boolean isOfflineMode() {
        return Request.getRequestService() instanceof OfflineRequestService;
    }

    public static void applyRuntimeProcessors(OfflineRequestService service) {
        service.registerRequestProcessor(
                AuthRequest.class, (r) -> {
                    var permissions = new ClientPermissions();
                    String login = r.login;
                    if (login == null && r.password instanceof AuthOAuthPassword oAuthPassword) {
                        login = oAuthPassword.accessToken;
                    }
                    if (login == null) {
                        login = "Player";
                    }
                    return new AuthRequestEvent(
                            permissions,
                            new PlayerProfile(
                                    UUID.nameUUIDFromBytes(login.getBytes(StandardCharsets.UTF_8)), login,
                                    new HashMap<>(), new HashMap<>()), SecurityHelper.randomStringToken(), "", null,
                            new AuthRequestEvent.OAuthRequestEvent(
                                    login, null, 0));
                });
        service.registerRequestProcessor(
                ProfilesRequest.class, (r) -> {
                    JavaFXApplication application = JavaFXApplication.getInstance();
                    List<ClientProfile> profileList = application.runtimeSettings.profiles == null
                            ? List.of()
                            : application.runtimeSettings.profiles.stream()
                                    .filter(java.util.Objects::nonNull)
                                    .filter(profile -> isInstalledPath(profile.getDir())
                                            && isInstalledPath(profile.getAssetDir()))
                                    .collect(Collectors.toList());
                    return new ProfilesRequestEvent(profileList);
                });
    }

    private static boolean isInstalledPath(String relativePath) {
        if (relativePath == null || relativePath.isBlank() || DirBridge.dirUpdates == null) return false;
        try {
            Path updatesRoot = DirBridge.dirUpdates.toAbsolutePath().normalize().toRealPath();
            Path candidate = updatesRoot.resolve(relativePath).normalize();
            if (!candidate.startsWith(updatesRoot) || !Files.isDirectory(candidate)) return false;
            return candidate.toRealPath().startsWith(updatesRoot);
        } catch (IOException | SecurityException invalidPath) {
            return false;
        }
    }
}
