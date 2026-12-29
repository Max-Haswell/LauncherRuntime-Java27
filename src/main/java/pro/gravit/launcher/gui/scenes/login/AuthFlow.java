package pro.gravit.launcher.gui.scenes.login;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pro.gravit.launcher.base.events.request.AuthRequestEvent;
import pro.gravit.launcher.base.request.RequestException;
import pro.gravit.launcher.core.api.method.AuthMethod;
import pro.gravit.launcher.core.api.method.AuthMethodDetails;
import pro.gravit.launcher.core.api.method.AuthMethodPassword;
import pro.gravit.launcher.core.api.method.details.*;
import pro.gravit.launcher.core.api.method.password.AuthChainPassword;
import pro.gravit.launcher.core.api.method.password.AuthPlainPassword;
import pro.gravit.launcher.core.api.model.SelfUser;
import pro.gravit.launcher.core.backend.LauncherBackendAPIHolder;
import pro.gravit.launcher.core.backend.UserSettings;
import pro.gravit.launcher.gui.scenes.login.methods.*;
import pro.gravit.launcher.runtime.backend.BackendSettings;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public class AuthFlow {

    private static final Logger logger =
            LoggerFactory.getLogger(AuthFlow.class);

    public Map<Class<? extends AuthMethodDetails>, AbstractAuthMethod<? extends AuthMethodDetails>> authMethods = new HashMap<>(
            8);
    private final LoginScene.LoginSceneAccessor accessor;
    private final List<Integer> authFlow = new ArrayList<>();
    private AuthMethod authAvailability;
    private volatile AbstractAuthMethod<AuthMethodDetails> authMethodOnShow;
    private final Consumer<SuccessAuth> onSuccessAuth;
    public boolean isLoginStarted;

    public AuthFlow(LoginScene.LoginSceneAccessor accessor, Consumer<SuccessAuth> onSuccessAuth) {
        this.accessor = accessor;
        this.onSuccessAuth = onSuccessAuth;
        authMethods.put(AuthPasswordDetails.class, new LoginAndPasswordAuthMethod(accessor));
        authMethods.put(AuthWebDetails.class, new WebAuthMethod(accessor));
        authMethods.put(AuthDeviceFlowDetails.class, new DeviceFlowAuthMethod(accessor));
        authMethods.put(AuthTotpDetails.class, new TotpAuthMethod(accessor));
        authMethods.put(AuthLoginOnlyDetails.class, new LoginOnlyAuthMethod(accessor));
    }

    public void init(AuthMethod authAvailability) {
        this.authAvailability = authAvailability;
        reset();
    }

    public void reset() {
        authFlow.clear();
        authFlow.add(0);
        if (authMethodOnShow != null) {
            authMethodOnShow.onUserCancel();
        }
        if (!accessor.isEmptyContent()) {
            accessor.clearContent();
            accessor.setState(AuthButton.AuthButtonState.ACTIVE);
        }
        if (authMethodOnShow != null && !authMethodOnShow.isOverlay()) {
            loginWithGui();
        }
        authMethodOnShow = null;
        for (var e : authMethods.values()) {
            e.reset();
        }
    }

    private CompletableFuture<LoginAndPasswordResult> tryLogin(String resentLogin,
            AuthMethodPassword resentPassword, String rawPassword) {
        CompletableFuture<LoginAndPasswordResult> authFuture = null;
        if (resentPassword != null) {
            authFuture = new CompletableFuture<>();
            authFuture.complete(new LoginAndPasswordResult(resentLogin, resentPassword, rawPassword));
        }
        List<AuthMethodDetails> detailsList = authAvailability.getDetails();
        for (int i : authFlow) {
            if (i < 0 || i >= detailsList.size() || detailsList.get(i) == null) {
                return CompletableFuture.failedFuture(new IllegalStateException(
                        "Authentication flow references an unavailable method at index " + i));
            }
            var details = detailsList.get(i);
            final AbstractAuthMethod<AuthMethodDetails> authMethod;
            try {
                authMethod = detailsToMethod(details);
            } catch (IllegalArgumentException unsupportedMethod) {
                return CompletableFuture.failedFuture(unsupportedMethod);
            }
            if (authFuture == null) authFuture = authMethod.show(details).thenCompose((x) -> {
                authMethodOnShow = authMethod;
                return CompletableFuture.completedFuture(x);
            }).thenCompose((e) -> authMethod.auth(details)).thenCompose((x) -> {
                authMethodOnShow = null;
                return CompletableFuture.completedFuture(x);
            });
            else {
                authFuture = authFuture.thenCompose(e -> authMethod.show(details).thenApply(x -> e));
                authFuture = authFuture.thenCompose((x) -> {
                    authMethodOnShow = authMethod;
                    return CompletableFuture.completedFuture(x);
                });
                authFuture = authFuture.thenCompose(first -> authMethod.auth(details).thenApply(second -> {
                    AuthMethodPassword password;
                    String login = null;
                    if (first.login != null) {
                        login = first.login;
                    }
                    if (second.login != null) {
                        login = second.login;
                    }
                    if (first.password instanceof AuthChainPassword authMultiPassword) {
                        password = first.password;
                        if (second.password != null) authMultiPassword.list().add(second.password);
                    } else {
                        List<AuthMethodPassword> passwords = new ArrayList<>(2);
                        if (first.password != null) passwords.add(first.password);
                        if (second.password != null) passwords.add(second.password);
                        password = passwords.isEmpty() ? null
                                : passwords.size() == 1 ? passwords.get(0) : new AuthChainPassword(passwords);
                    }
                    return new LoginAndPasswordResult(login, password,
                            first.rawPassword() != null ? first.rawPassword() : second.rawPassword());
                }));
                authFuture = authFuture.thenCompose((x) -> {
                    authMethodOnShow = null;
                    return CompletableFuture.completedFuture(x);
                });
            }
            authFuture = authFuture.thenCompose(e -> authMethod.hide().thenApply(x -> e));
        }
        return authFuture == null
                ? CompletableFuture.failedFuture(new IllegalStateException("Authentication flow contains no usable methods"))
                : authFuture;
    }

    public AbstractAuthMethod<AuthMethodDetails> getAuthMethodOnShow() {
        return authMethodOnShow;
    }

    private void start(CompletableFuture<SuccessAuth> result, String resentLogin,
            AuthMethodPassword resentPassword, String rawPassword) {
        if (authAvailability == null || authAvailability.getDetails() == null
                || authAvailability.getDetails().isEmpty()) {
            IllegalStateException error = new IllegalStateException("No authentication methods are available for this server");
            isLoginStarted = false;
            result.completeExceptionally(error);
            accessor.errorHandle(error);
            return;
        }
        CompletableFuture<LoginAndPasswordResult> authFuture = tryLogin(resentLogin, resentPassword, rawPassword);
        authFuture.thenAccept(e -> login(e.login, e.password, e.rawPassword(), result)).exceptionally((error) -> {
            Throwable cause = error;
            while (cause.getCause() != null && cause.getCause() != cause) {
                cause = cause.getCause();
            }
            reset();
            isLoginStarted = false;
            result.completeExceptionally(cause);
            if (cause instanceof AbstractAuthMethod.UserAuthCanceledException) {
                return null;
            }
            accessor.errorHandle(cause);
            return null;
        });
    }

    private CompletableFuture<SuccessAuth> start() {
        CompletableFuture<SuccessAuth> result = new CompletableFuture<>();
        start(result, null, null, null);
        return result;
    }


    private void login(String login, AuthMethodPassword password, String rawPassword,
            CompletableFuture<SuccessAuth> result) {
        isLoginStarted = true;
        var application = accessor.getApplication();
        logger.debug("Starting authentication using the selected method");
        accessor.processing(LauncherBackendAPIHolder.getApi().authorize(login, password), application.getTranslation("runtime.overlay.processing.text.auth"),
                            (event) -> result.complete(new SuccessAuth(event, login, password, rawPassword)), (error) -> {
                    if (error == null) {
                        isLoginStarted = false;
                        IllegalStateException failure = new IllegalStateException(
                                "Authentication failed without an error code");
                        result.completeExceptionally(failure);
                        accessor.errorHandle(failure);
                        return;
                    }
                    if (error.equals(AuthRequestEvent.OAUTH_TOKEN_INVALID)) {
                        isLoginStarted = false;
                        result.completeExceptionally(new RequestException(error));
                    } else if (error.equals(AuthRequestEvent.TWO_FACTOR_NEED_ERROR_MESSAGE)) {
                        authFlow.clear();
                        authFlow.add(1);
                        accessor.runInFxThread(() -> start(result, login, password, rawPassword));
                    } else if (error.startsWith(AuthRequestEvent.ONE_FACTOR_NEED_ERROR_MESSAGE_PREFIX)) {
                        try {
                            List<Integer> newAuthFlow = new ArrayList<>();
                            List<AuthMethodDetails> availableDetails = authAvailability.getDetails();
                            String encodedFlow = error.substring(
                                    AuthRequestEvent.ONE_FACTOR_NEED_ERROR_MESSAGE_PREFIX.length() + 1);
                            for (String value : encodedFlow.split("\\.", -1)) {
                                int index = Integer.parseInt(value);
                                if (availableDetails == null || index < 0 || index >= availableDetails.size()) {
                                    throw new IllegalArgumentException("Authentication method index is out of range: " + index);
                                }
                                newAuthFlow.add(index);
                            }
                            if (newAuthFlow.isEmpty()) {
                                throw new IllegalArgumentException("Authentication flow is empty");
                            }
                            authFlow.clear();
                            authFlow.addAll(newAuthFlow);
                            accessor.runInFxThread(() -> start(result, login, password, rawPassword));
                        } catch (RuntimeException invalidFlow) {
                            isLoginStarted = false;
                            authFlow.clear();
                            authFlow.add(0);
                            IllegalStateException failure = new IllegalStateException(
                                    "Server returned an invalid authentication flow", invalidFlow);
                            result.completeExceptionally(failure);
                            accessor.errorHandle(failure);
                        }
                    } else {
                        isLoginStarted = false;
                        authFlow.clear();
                        authFlow.add(0);
                        RequestException failure = new RequestException(error);
                        result.completeExceptionally(failure);
                        accessor.errorHandle(failure);
                    }
                });
    }

    void loginWithGui() {
        accessor.setState(AuthButton.AuthButtonState.UNACTIVE);
        {
            var method = getAuthMethodOnShow();
            if (method != null) {
                method.onAuthClicked();
                return;
            }
        }

        // Пробуем тихую авторизацию только если токен есть И провайдер совпадает с сохранённым
        if (hasOAuthToken()) {
            tryAutoLogin().thenAccept(success -> {
                if (!success) {
                    accessor.runInFxThread(() -> start().thenAccept((result) -> {
                        if (onSuccessAuth != null) {
                            onSuccessAuth.accept(result);
                        }
                    }));
                }
            });
            return;
        }

        start().thenAccept((result) -> {
            if (onSuccessAuth != null) {
                onSuccessAuth.accept(result);
            }
        });
    }

    private boolean hasOAuthToken() {
        UserSettings settings = LauncherBackendAPIHolder.getApi().getUserSettings("backend", (a) -> null);
        if (settings instanceof BackendSettings backendSettings) {
            return backendSettings.auth != null && backendSettings.auth.accessToken != null;
        }
        return false;
    }

    public void loginWithSavedCredentials(String login, String password) {
        if (authAvailability == null || login == null || login.isBlank() || password == null) return;
        accessor.setState(AuthButton.AuthButtonState.UNACTIVE);
        CompletableFuture<SuccessAuth> result = new CompletableFuture<>();
        login(login, new AuthPlainPassword(password), password, result);
        result.thenAccept(success -> {
            if (onSuccessAuth != null) onSuccessAuth.accept(success);
        });
    }

    public CompletableFuture<Boolean> tryAutoLogin() {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        accessor.processing(
                LauncherBackendAPIHolder.getApi().tryAuthorize(),
                accessor.getApplication().getTranslation("runtime.overlay.processing.text.auth"),
                (user) -> {
                    onSuccessAuth.accept(new SuccessAuth(user, null, null));
                    result.complete(true);
                },
                (error) -> result.complete(false)
        );
        return result;
    }


    @SuppressWarnings("unchecked")
    private AbstractAuthMethod<AuthMethodDetails> detailsToMethod(AuthMethodDetails details) {
        AbstractAuthMethod<? extends AuthMethodDetails> method = authMethods.get(details.getClass());
        if (method == null) {
            throw new IllegalArgumentException("Unsupported authentication method details: "
                    + details.getClass().getName());
        }
        return (AbstractAuthMethod<AuthMethodDetails>) method;
    }

    public void prepare() {
        authMethods.forEach((k, v) -> v.prepare());
    }

    public record LoginAndPasswordResult(String login, AuthMethodPassword password, String rawPassword) {
        public LoginAndPasswordResult(String login, AuthMethodPassword password) {
            this(login, password, null);
        }
    }

    public record SuccessAuth(SelfUser user, String recentLogin,
                              AuthMethodPassword recentPassword, String rawPassword) {
        public SuccessAuth(SelfUser user, String recentLogin, AuthMethodPassword recentPassword) {
            this(user, recentLogin, recentPassword, null);
        }
    }
}