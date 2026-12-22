package fr.a21assistant.devices;

/** Genre d'un appareil Bluetooth relié à A21. */
public enum DeviceKind {
    WATCH("Montre"),
    GLASSES("Lunettes"),
    OTHER("Autre appareil");

    public final String label;

    DeviceKind(String label) { this.label = label; }
}
