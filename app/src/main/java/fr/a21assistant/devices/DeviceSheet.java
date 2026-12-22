package fr.a21assistant.devices;

import java.util.ArrayList;
import java.util.List;

/**
 * Ce qu'A21 a lu d'un appareil : son nom, son fabricant, sa batterie, ses services.
 * Java pur : testé sur une JVM normale.
 */
public final class DeviceSheet {
    public String name = "";
    public String address = "";
    public DeviceKind kind = DeviceKind.OTHER;
    public String manufacturer = "";
    public String model = "";
    public String firmware = "";
    /** Pourcentage de batterie, ou -1 si l'appareil ne le donne pas. */
    public int battery = -1;
    public final List<String> services = new ArrayList<>();

    public boolean speaksMoyoung() {
        return services.contains("0xFEEA")
                || MoyoungFrame.versionFromManufacturer(manufacturer) != MoyoungFrame.Version.UNKNOWN;
    }

    /** Le protocole que l'appareil parle, en clair. */
    public String protocol() {
        switch (MoyoungFrame.versionFromManufacturer(manufacturer)) {
            case V2: return "Moyoung version 2 (Da Fit)";
            case V1: return "Moyoung version 1 (Da Fit)";
            default: return services.contains("0xFEEA") ? "Moyoung (Da Fit), version non lue" : "inconnu";
        }
    }

    public String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append(name.isEmpty() ? "Appareil sans nom" : name).append(" · ").append(kind.label).append('\n');
        sb.append("Adresse : ").append(address).append('\n');
        if (!manufacturer.isEmpty()) sb.append("Fabricant : ").append(manufacturer).append('\n');
        if (!model.isEmpty()) sb.append("Modèle : ").append(model).append('\n');
        if (!firmware.isEmpty()) sb.append("Logiciel interne : ").append(firmware).append('\n');
        sb.append("Batterie : ").append(battery < 0 ? "non communiquée" : battery + " %").append('\n');
        sb.append("Protocole : ").append(protocol()).append('\n');
        sb.append("Services : ").append(services.isEmpty() ? "aucun lu" : join(services));
        return sb.toString();
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(s);
        }
        return sb.toString();
    }
}
