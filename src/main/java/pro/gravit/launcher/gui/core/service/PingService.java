package pro.gravit.launcher.gui.core.service;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import pro.gravit.launcher.core.backend.LauncherBackendAPI;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class PingService {
    private final Map<UUID, ObjectProperty<PingServerReport>> reports = new ConcurrentHashMap<>();

    public ObservableValue<PingServerReport> getPingReport(UUID serverName) {
        return getPingReportProperty(serverName);
    }

    public ObjectProperty<PingServerReport> getPingReportProperty(UUID serverName) {
        return reports.computeIfAbsent(serverName, k -> new SimpleObjectProperty<>());
    }

    public void addReports(Map<UUID, PingServerReport> map) {
        map.forEach((k, v) -> {
            getPingReportProperty(k).set(v);
        });
    }

    public void addReport(UUID name, LauncherBackendAPI.ServerPingInfo result) {
        addReport(name, result, -1);
    }

    public void addReport(UUID name, LauncherBackendAPI.ServerPingInfo result, long latencyMillis) {
        PingServerReport value = new PingServerReport(name, result.getMaxOnline(), result.getOnline(), latencyMillis);
        getPingReportProperty(name).set(value);
    }

    public void markUnavailable(UUID name) {
        getPingReportProperty(name).set(new PingServerReport(name, -1, -1, -1));
    }

    public void remove(UUID profileId) {
        ObjectProperty<PingServerReport> report = reports.remove(profileId);
        if (report != null) report.set(null);
    }

    public void clear() {
        reports.values().forEach(report -> report.set(null));
        reports.clear();
    }

    public static class PingServerReport {
        public final UUID name;
        public final int maxPlayers;
        public final int playersOnline;
        public final long latencyMillis;

        public PingServerReport(UUID name, int maxPlayers, int playersOnline, long latencyMillis) {
            this.name = name;
            this.maxPlayers = maxPlayers;
            this.playersOnline = playersOnline;
            this.latencyMillis = latencyMillis;
        }
    }
}
