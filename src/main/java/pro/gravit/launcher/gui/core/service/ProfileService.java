package pro.gravit.launcher.gui.core.service;

import pro.gravit.launcher.core.api.features.ProfileFeatureAPI;
import pro.gravit.launcher.gui.core.JavaFXApplication;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class ProfileService {
    private volatile List<ProfileFeatureAPI.ClientProfile> profiles = List.of();
    private volatile ProfileFeatureAPI.ClientProfile currentProfile;
    private final JavaFXApplication application;

    public ProfileService(JavaFXApplication application) {
        this.application = application;
    }

    public List<ProfileFeatureAPI.ClientProfile> getProfiles() {
        return profiles;
    }

    public void setProfiles(List<ProfileFeatureAPI.ClientProfile> profiles) {
        if (profiles == null || profiles.isEmpty()) {
            this.profiles = List.of();
            return;
        }
        ArrayList<ProfileFeatureAPI.ClientProfile> snapshot = new ArrayList<>(profiles);
        snapshot.removeIf(Objects::isNull);
        this.profiles = Collections.unmodifiableList(snapshot);
    }

    public ProfileFeatureAPI.ClientProfile getCurrentProfile() {
        return currentProfile;
    }

    public void setCurrentProfile(ProfileFeatureAPI.ClientProfile currentProfile) {
        this.currentProfile = currentProfile;
    }
}
