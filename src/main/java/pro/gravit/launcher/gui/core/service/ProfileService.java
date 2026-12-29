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
        ArrayList<ProfileFeatureAPI.ClientProfile> snapshot = profiles == null
                ? new ArrayList<>() : new ArrayList<>(profiles);
        snapshot.removeIf(profile -> profile == null || profile.getUUID() == null);
        this.profiles = Collections.unmodifiableList(snapshot);

        ProfileFeatureAPI.ClientProfile selected = currentProfile;
        if (selected != null) {
            currentProfile = snapshot.stream()
                    .filter(profile -> Objects.equals(profile.getUUID(), selected.getUUID()))
                    .findFirst()
                    .orElse(null);
        }
    }

    public ProfileFeatureAPI.ClientProfile getCurrentProfile() {
        return currentProfile;
    }

    public void setCurrentProfile(ProfileFeatureAPI.ClientProfile currentProfile) {
        this.currentProfile = currentProfile;
    }
}
