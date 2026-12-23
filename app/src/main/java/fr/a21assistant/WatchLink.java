package fr.a21assistant;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

import fr.a21assistant.devices.GloryFitProCommands;
import fr.a21assistant.devices.GloryFitProHealth;
import fr.a21assistant.devices.GloryFitProReading;
import fr.a21assistant.devices.GloryFitProReassembler;
import fr.a21assistant.devices.HealthLog;
import fr.a21assistant.devices.MoyoungFrame;

/**
 * Liaison avec la montre GloryFit Pro (OUKITEL BT12 et montres de la même famille).
 * Un seul exemplaire pour toute l'appli : la liaison survit quand on quitte l'écran Montre.
 *
 * A21 écrit ses commandes sur la caractéristique 0x34F1 du service 0x56FF, et nulle part
 * ailleurs : les services de mise à jour du logiciel de la montre (e49a…) ne sont jamais touchés.
 * La montre répond sur 0x34F2 ; 0x35F2 est écoutée aussi.
 *
 * Tout l'état est lu et modifié sur le fil de l'écran. Journal Android : étiquette « A21Montre ».
 */
@SuppressLint("MissingPermission")
final class WatchLink {
    interface Listener {
        void onWatchChanged();
    }

    static final String TAG = "A21Montre";
    private static final int JOURNAL_MAX = 60;
    private static final int WANTED_MTU = 247;
    private static final long LINK_TIMEOUT_MS = 20_000;
    /** Entre deux morceaux d'une même commande. */
    private static final long CHUNK_GAP_MS = 60;
    /** Après une commande, avant la suivante : la montre répond à une commande à la fois. */
    private static final long COMMAND_GAP_MS = 350;
    private static final long WRITE_WATCHDOG_MS = 1_500;
    private static final long MTU_WAIT_MS = 2_000;
    private static final long RING_MS = 5_000;
    /** Délais avant de se remettre en attente de la montre, de plus en plus longs. */
    private static final long[] RETRY_MS = {3_000, 10_000, 30_000, 60_000};
    private static final long INDEX_WAIT_MS = 1_500;
    private static final long HEALTH_WAIT_MS = 8_000;
    /** Nombre de trames de mesures demandées au plus en une lecture. */
    private static final int FRAMES_MAX = 8;

    private static final UUID FRAME_SERVICE = uuid16(0x56FF);
    private static final UUID FRAME_WRITE = uuid16(0x34F1);
    private static final UUID FRAME_NOTIFY = uuid16(0x34F2);
    private static final UUID SIDE_SERVICE = uuid16(0x55FF);
    private static final UUID SIDE_NOTIFY = uuid16(0x35F2);
    private static final UUID CLIENT_CONFIG = uuid16(0x2902);

    private static WatchLink instance;

    static synchronized WatchLink get(Context context) {
        if (instance == null) instance = new WatchLink(context.getApplicationContext());
        return instance;
    }

    /** Une trame en attente d'envoi. */
    private static final class Out {
        final byte[] frame;
        final long gapAfter;

        Out(byte[] frame, long gapAfter) {
            this.frame = frame;
            this.gapAfter = gapAfter;
        }
    }

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> journal = new ArrayDeque<>();
    private final ArrayDeque<BluetoothGattCharacteristic> toSubscribe = new ArrayDeque<>();
    private final ArrayDeque<Out> out = new ArrayDeque<>();
    private final GloryFitProReassembler reassembler = new GloryFitProReassembler();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.FRANCE);
    private Listener listener;
    private Listener watcher;

    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writer;
    private int session;
    private int subscribed;
    private boolean discovering;
    private int mtu = 23;
    private int watchMax;
    private boolean writing;
    private int writeTicket;
    private long currentGap;
    private boolean notificationsOn;
    private int notificationId;
    private long historyStart;
    private long historyEnd;
    /** La montre est voulue reliée : A21 se relie de lui-même quand la liaison tombe. */
    private boolean wanted;
    private String wantedAddress = "";
    private int retries;
    private boolean framesAsked;

    boolean connecting;
    boolean linked;
    /** A21 attend que la montre revienne à portée pour se relier de lui-même. */
    boolean waiting;
    boolean ringing;
    /** Pourcentage de batterie, -1 tant qu'il n'est pas connu. */
    int battery = -1;
    boolean charging;
    String model = "";
    String firmware = "";
    String hardware = "";
    int steps = -1;
    int calories = -1;
    int distanceMeters = -1;
    /** Les mesures lues sur la montre et celles qu'elle pousse, minute par minute. Jamais écrites sur disque. */
    final HealthLog health = new HealthLog();
    /** Les phases de sommeil de la dernière lecture ; null tant qu'aucune lecture n'a répondu. */
    List<GloryFitProHealth.Sleep> sleep;
    /** Dernière fréquence cardiaque poussée par la montre, -1 tant qu'il n'y en a pas. */
    int liveHeart = -1;
    /** Heure du téléphone (millisecondes) à l'arrivée de cette fréquence. */
    long liveHeartAt;
    /** Heure du téléphone (millisecondes) de la dernière lecture des mesures ; 0 = jamais. */
    long healthReadAt;
    /** Une lecture des mesures est en cours. */
    boolean healthReading;
    /**
     * Écart, en secondes, entre l'horloge de la montre et celle du téléphone (à ajouter aux heures
     * de la montre). Mesuré sur ce qu'elle pousse ; Long.MIN_VALUE tant qu'il n'est pas connu.
     */
    long clockSkew = Long.MIN_VALUE;
    /** Pourquoi la dernière liaison s'est arrêtée ; vide quand tout va bien. */
    String lastProblem = "";

    private WatchLink(Context app) {
        this.app = app;
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Un second écouteur, pour le service de liaison : les écrans gardent le premier. */
    void setWatcher(Listener watcher) {
        this.watcher = watcher;
    }

    // ------------------------------------------------------------------ liaison

    /**
     * Relie la montre, et la garde reliée : si la liaison tombe ou ne se fait pas, A21 attend que
     * la montre revienne à portée et se relie de lui-même, jusqu'à {@link #disconnect()}.
     */
    void connect(String address) {
        if (address == null || address.isEmpty() || linked || connecting) return;
        wanted = true;
        wantedAddress = address;
        retries = 0;
        open(false);
    }

    /**
     * Ouvre la liaison. {@code background} : Android attend la montre sans limite de temps et se
     * connecte dès qu'elle est à portée (connexion « automatique » du Bluetooth), au lieu d'un
     * essai direct de vingt secondes.
     */
    private void open(boolean background) {
        BluetoothManager manager = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            problem("Le Bluetooth est éteint. Allume-le : A21 reliera la montre.");
            retryLater();
            return;
        }
        final int mine = ++session;
        connecting = true;
        waiting = background;
        if (!background) lastProblem = "";
        resetLinkState();
        note(background ? "en attente de la montre…" : "connexion à la montre…");
        try {
            BluetoothDevice device = adapter.getRemoteDevice(wantedAddress);
            gatt = device.connectGatt(app, background, new Callback(mine), BluetoothDevice.TRANSPORT_LE);
        } catch (IllegalArgumentException | SecurityException e) {
            // Adresse invalide ou autorisation retirée : insister ne servirait à rien.
            wanted = false;
            close("Connexion impossible : " + e.getMessage());
            return;
        }
        changed();
        if (background) return;
        main.postDelayed(() -> {
            if (mine == session && connecting && !linked) {
                close("Pas de réponse de la montre. Allume-la et pose-la près du téléphone.");
            }
        }, LINK_TIMEOUT_MS);
    }

    /** Programme un nouvel essai, de plus en plus espacé, tant que la montre est voulue reliée. */
    private void retryLater() {
        if (!wanted || wantedAddress.isEmpty()) return;
        long delay = RETRY_MS[Math.min(retries, RETRY_MS.length - 1)];
        retries++;
        waiting = true;
        final int mine = session;
        main.postDelayed(() -> {
            if (mine == session && wanted && !linked && !connecting) open(true);
        }, delay);
        changed();
    }

    void disconnect() {
        wanted = false;
        waiting = false;
        if (linked && ringing) {
            // On laisse à l'arrêt de la sonnerie le temps de partir avant de couper.
            ringing = false;
            out.clear();
            writeNow(GloryFitProCommands.findWatch(false));
            final int mine = session;
            main.postDelayed(() -> {
                if (mine == session) cut();
            }, 300);
            return;
        }
        cut();
    }

    private void cut() {
        close(null);
        note("liaison coupée par A21");
        changed();
    }

    /** Ferme la liaison. {@code why} est noté comme problème s'il n'est pas null. */
    private void close(String why) {
        session++;
        connecting = false;
        linked = false;
        ringing = false;
        resetLinkState();
        BluetoothGatt g = gatt;
        gatt = null;
        writer = null;
        if (g != null) {
            try {
                g.disconnect();
                g.close();
            } catch (SecurityException ignored) {
                // Autorisation retirée entre-temps : Android a déjà coupé la liaison.
            }
        }
        waiting = false;
        if (why != null) {
            problem(why);
            retryLater();
        }
    }

    private void resetLinkState() {
        subscribed = 0;
        discovering = false;
        mtu = 23;
        watchMax = 0;
        writing = false;
        writeTicket++;
        notificationsOn = false;
        healthReading = false;
        framesAsked = false;
        toSubscribe.clear();
        out.clear();
        reassembler.reset();
    }

    private void problem(String text) {
        // Pendant l'attente, le même problème revient à chaque essai : on ne le note qu'une fois.
        if (!text.equals(lastProblem)) note(text);
        lastProblem = text;
        changed();
    }

    private final class Callback extends BluetoothGattCallback {
        private final int mine;

        Callback(int mine) { this.mine = mine; }

        @Override public void onConnectionStateChange(BluetoothGatt g, int code, int newState) {
            main.post(() -> {
                if (mine != session) return;
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    note("montre jointe (code " + code + ")");
                    boolean asked;
                    try {
                        asked = g.requestMtu(WANTED_MTU);
                    } catch (SecurityException e) {
                        asked = false;
                    }
                    if (!asked) discover(g);
                    // Si le téléphone ne répond rien sur la taille de paquet, on continue sans elle.
                    else main.postDelayed(() -> {
                        if (mine == session && connecting) discover(g);
                    }, MTU_WAIT_MS);
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    close("Liaison fermée par la montre (code " + code + ").");
                }
            });
        }

        @Override public void onMtuChanged(BluetoothGatt g, int size, int code) {
            main.post(() -> {
                if (mine != session) return;
                if (code == BluetoothGatt.GATT_SUCCESS) mtu = size;
                note("taille de paquet : " + mtu + " octets");
                discover(g);
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int code) {
            main.post(() -> {
                if (mine != session) return;
                if (code != BluetoothGatt.GATT_SUCCESS) {
                    close("Services illisibles (code " + code + ").");
                    return;
                }
                BluetoothGattService frames = g.getService(FRAME_SERVICE);
                writer = frames == null ? null : frames.getCharacteristic(FRAME_WRITE);
                queue(g, FRAME_SERVICE, FRAME_NOTIFY);
                queue(g, SIDE_SERVICE, SIDE_NOTIFY);
                if (writer == null || toSubscribe.isEmpty()) {
                    close("Cette montre n'a pas les services GloryFit Pro : A21 ne sait pas lui parler.");
                    return;
                }
                subscribeNext(g);
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int code) {
            main.post(() -> {
                if (mine != session) return;
                if (code == BluetoothGatt.GATT_SUCCESS) subscribed++;
                else note("abonnement refusé (code " + code + ")");
                subscribeNext(g);
            });
        }

        /** Android 12 et avant. */
        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int code) {
            byte[] value = c.getValue();
            readDone(c.getUuid(), value == null ? null : value.clone(), code);
        }

        /** Android 13 et après. */
        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value, int code) {
            readDone(c.getUuid(), value == null ? null : value.clone(), code);
        }

        private void readDone(UUID uuid, byte[] value, int code) {
            main.post(() -> {
                if (mine != session || linked) return;
                if (FRAME_WRITE.equals(uuid) && code == BluetoothGatt.GATT_SUCCESS && value != null && value.length >= 2) {
                    int announced = ((value[0] & 0xFF) << 8) | (value[1] & 0xFF);
                    if (announced >= 17 && announced <= 517) watchMax = announced;
                    Log.i(TAG, "lecture de 34f1 : " + MoyoungFrame.hex(value));
                }
                ready();
            });
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int code) {
            main.post(() -> {
                if (mine != session) return;
                if (code != BluetoothGatt.GATT_SUCCESS) note("écriture refusée par la montre (code " + code + ")");
                wrote(writeTicket, currentGap);
            });
        }

        /** Android 12 et avant. */
        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] value = c.getValue();
            deliver(c.getUuid(), value == null ? null : value.clone());
        }

        /** Android 13 et après : la valeur arrive avec l'appel. */
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            deliver(c.getUuid(), value == null ? null : value.clone());
        }

        private void deliver(UUID uuid, byte[] value) {
            main.post(() -> {
                if (mine == session) heard(uuid, value);
            });
        }
    }

    private void discover(BluetoothGatt g) {
        if (discovering) return;
        discovering = true;
        boolean started;
        try {
            started = g.discoverServices();
        } catch (SecurityException e) {
            started = false;
        }
        if (!started) close("La montre n'a pas donné ses services.");
    }

    private void queue(BluetoothGatt g, UUID service, UUID characteristic) {
        BluetoothGattService s = g.getService(service);
        BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(characteristic);
        if (c != null) toSubscribe.add(c);
    }

    /** Demande à recevoir les réponses et les annonces de la montre, un canal après l'autre. */
    @SuppressWarnings("deprecation")
    private void subscribeNext(BluetoothGatt g) {
        while (true) {
            BluetoothGattCharacteristic c = toSubscribe.poll();
            if (c == null) {
                if (subscribed == 0) {
                    close("La montre a refusé l'écoute.");
                    return;
                }
                askWatchMax(g);
                return;
            }
            try {
                BluetoothGattDescriptor d = c.getDescriptor(CLIENT_CONFIG);
                if (d != null && g.setCharacteristicNotification(c, true)) {
                    d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    if (g.writeDescriptor(d)) return;
                }
            } catch (SecurityException ignored) {
                // On passe au canal suivant.
            }
            note("canal indisponible");
        }
    }

    /** La montre annonce, à la lecture de 0x34F1, la longueur de paquet qu'elle accepte. */
    private void askWatchMax(BluetoothGatt g) {
        boolean asked = false;
        BluetoothGattCharacteristic c = writer;
        if (c != null && (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
            try {
                asked = g.readCharacteristic(c);
            } catch (SecurityException e) {
                asked = false;
            }
        }
        if (!asked) {
            ready();
            return;
        }
        final int mine = session;
        main.postDelayed(() -> {
            if (mine == session && connecting && !linked) ready();
        }, WRITE_WATCHDOG_MS);
    }

    private void ready() {
        if (linked || gatt == null) return;
        connecting = false;
        waiting = false;
        retries = 0;
        lastProblem = "";
        linked = true;
        note("montre reliée (" + subscribed + " canal ou canaux, morceaux de "
                + GloryFitProCommands.sliceFor(mtu, watchMax) + " octets)");
        changed();
        refresh();
    }

    // ------------------------------------------------------------------ envoi

    private void send(String what, byte[] frame) {
        send(what, Collections.singletonList(frame));
    }

    private void send(String what, List<byte[]> frames) {
        if (!linked) return;
        note(what + " : commande envoyée");
        for (int i = 0; i < frames.size(); i++) {
            out.add(new Out(frames.get(i), i == frames.size() - 1 ? COMMAND_GAP_MS : CHUNK_GAP_MS));
        }
        changed();
        pump();
    }

    private void pump() {
        if (writing || !linked) return;
        Out next = out.poll();
        if (next == null) return;
        Log.i(TAG, "envoi : " + MoyoungFrame.hex(next.frame));
        if (!writeNow(next.frame)) {
            out.clear();
            note("la montre n'a pas pris la commande");
            changed();
            return;
        }
        writing = true;
        currentGap = next.gapAfter;
        // Si Android ne confirme pas l'écriture, on continue quand même au bout d'un moment.
        wrote(++writeTicket, WRITE_WATCHDOG_MS + next.gapAfter);
    }

    /** Passe à la trame suivante après {@code delay}, une seule fois par écriture. */
    private void wrote(int ticket, long delay) {
        main.postDelayed(() -> {
            if (ticket != writeTicket || !writing) return;
            writing = false;
            pump();
        }, delay);
    }

    /** Écrit une trame sur 0x34F1, la seule caractéristique sur laquelle A21 écrit. */
    @SuppressWarnings("deprecation")
    private boolean writeNow(byte[] frame) {
        BluetoothGatt g = gatt;
        BluetoothGattCharacteristic c = writer;
        if (g == null || c == null || !FRAME_WRITE.equals(c.getUuid())) return false;
        int type = (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                return g.writeCharacteristic(c, frame, type) == BluetoothStatusCodes.SUCCESS;
            }
            c.setWriteType(type);
            c.setValue(frame);
            return g.writeCharacteristic(c);
        } catch (SecurityException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ commandes

    /** Relit la batterie, la fiche de la montre et le résumé du jour. */
    /** La batterie seule : une trame, pour la relire de loin en loin sans réveiller le reste. */
    void readBattery() {
        send("batterie", GloryFitProCommands.battery());
    }

    void refresh() {
        send("batterie", GloryFitProCommands.battery());
        send("fiche de la montre", GloryFitProCommands.deviceInfo());
        send("résumé du jour", GloryFitProCommands.daySummary());
    }

    void syncTime() {
        long now = System.currentTimeMillis();
        int offsetMinutes = TimeZone.getDefault().getOffset(now) / 60_000;
        send("mise à l'heure (" + zoneLabel(offsetMinutes) + ")", GloryFitProCommands.setTime(now / 1000, offsetMinutes));
    }

    /** Fait sonner ou vibrer la montre quelques secondes ; un second appel l'arrête tout de suite. */
    void ring() {
        if (!linked) return;
        if (ringing) {
            ringing = false;
            send("arrêt de la sonnerie", GloryFitProCommands.findWatch(false));
            return;
        }
        ringing = true;
        send("sonnerie de la montre", GloryFitProCommands.findWatch(true));
        final int mine = session;
        main.postDelayed(() -> {
            if (mine != session || !ringing) return;
            ringing = false;
            send("arrêt de la sonnerie", GloryFitProCommands.findWatch(false));
        }, RING_MS);
    }

    /** Affiche un texte sur la montre, comme une notification. */
    void notifyText(String title, String body) {
        if (!linked || body == null || body.trim().isEmpty()) return;
        int slice = GloryFitProCommands.sliceFor(mtu, watchMax);
        if (!notificationsOn) {
            notificationsOn = true;
            send("réglage des notifications", GloryFitProCommands.enableNotifications(true, true, slice));
        }
        notificationId = notificationId % 250 + 1;
        send("texte pour la montre", GloryFitProCommands.notification("A21", title, body.trim(), notificationId, slice));
    }

    /**
     * Lit ce que la montre enregistre : ses mesures par minute (cœur, SpO₂, pas…) et le sommeil
     * des sept derniers jours. La fenêtre déborde d'un demi-jour de chaque côté, parce que
     * l'horloge de la montre peut être décalée de plusieurs heures.
     */
    void syncHealth() {
        if (!linked) return;
        long now = System.currentTimeMillis() / 1000;
        historyStart = now - 36 * 3600;
        historyEnd = now + 14 * 3600;
        healthReading = true;
        framesAsked = false;
        send("index des mesures", GloryFitProCommands.historyIndex(historyStart, historyEnd));
        send("sommeil (7 jours)", GloryFitProCommands.historySleep(now - 7 * 24 * 3600, historyEnd));
        final int mine = session;
        // Si la montre ne donne pas son index, on demande quand même la première trame.
        main.postDelayed(() -> {
            if (mine == session && !framesAsked) askFrames(0);
        }, INDEX_WAIT_MS);
        main.postDelayed(() -> {
            if (mine != session || !healthReading) return;
            healthReading = false;
            changed();
        }, HEALTH_WAIT_MS);
    }

    /** Demande les trames de mesures 0 à {@code last} (bornées : une trame par jour sur la BT12). */
    private void askFrames(int last) {
        if (framesAsked || !linked) return;
        framesAsked = true;
        int top = Math.max(0, Math.min(last, FRAMES_MAX - 1));
        for (int frame = 0; frame <= top; frame++) {
            send("mesures, trame " + frame, GloryFitProCommands.historyMinutes(historyStart, historyEnd, frame));
        }
    }

    // ------------------------------------------------------------------ réception

    private void heard(UUID uuid, byte[] value) {
        String channel = FRAME_NOTIFY.equals(uuid) ? "34f2" : SIDE_NOTIFY.equals(uuid) ? "35f2" : "autre";
        Log.i(TAG, "reçu (" + channel + ") : " + MoyoungFrame.hex(value));
        if (!GloryFitProReassembler.isFrame(value)) {
            note("la montre dit (" + channel + ") : " + MoyoungFrame.hex(value));
            changed();
            return;
        }
        GloryFitProReassembler.Message message = reassembler.feed(value);
        if (message == null) return;
        if (message.group == GloryFitProCommands.HISTORY && message.chunked) {
            heardHistory(message);
            return;
        }
        if (message.group == GloryFitProCommands.HISTORY_INDEX && !message.chunked
                && message.mode == GloryFitProCommands.GET && message.op == GloryFitProCommands.OP_MINUTES) {
            // 01 c5 aa 01 | longueur | numéro de la dernière trame
            byte[] body = message.body();
            int last = 0;
            for (int i = 1; i < body.length && i <= 2; i++) last = (last << 8) | (body[i] & 0xFF);
            note("la montre range ses mesures en " + (last + 1) + " trame(s) au plus");
            askFrames(last);
            changed();
            return;
        }
        GloryFitProReading reading = GloryFitProReading.of(message);
        if (reading.battery >= 0) {
            battery = reading.battery;
            charging = Boolean.TRUE.equals(reading.charging);
        }
        if (!reading.model.isEmpty()) model = reading.model;
        if (!reading.firmware.isEmpty()) firmware = reading.firmware;
        if (!reading.hardware.isEmpty()) hardware = reading.hardware;
        if (reading.steps >= 0) steps = reading.steps;
        if (reading.calories >= 0) calories = reading.calories;
        if (reading.distanceMeters >= 0) distanceMeters = reading.distanceMeters;
        note(reading.text);
        changed();
    }

    /** Une suite de mesures du groupe 0xC6 : réponse à une lecture, ou poussée spontanée de la montre. */
    private void heardHistory(GloryFitProReassembler.Message message) {
        if (message.mode != GloryFitProCommands.GET) {
            heardLive(message);
            return;
        }
        if (message.op == GloryFitProCommands.OP_SLEEP) {
            sleep = GloryFitProHealth.decodeSleep(message.body());
            note("sommeil : " + sleepSummary());
        } else {
            List<GloryFitProHealth.Minute> minutes = GloryFitProHealth.decodeMinutes(message.body());
            health.merge(minutes);
            healthReadAt = System.currentTimeMillis();
            healthReading = false;
            // Le journal ne garde que le compte : les valeurs s'affichent dans l'écran Mesures.
            note("mesures : " + minutes.size() + " minute(s) reçue(s), " + health.size() + " en tout"
                    + (Boolean.FALSE.equals(message.checksumOk) ? " · contrôle faux : lecture peut-être incomplète" : ""));
        }
        changed();
    }

    /** La montre pousse la minute en cours : on la range, et on mesure l'écart de son horloge. */
    private void heardLive(GloryFitProReassembler.Message message) {
        if (message.op != GloryFitProCommands.OP_MINUTES) return;
        GloryFitProHealth.Minute minute = GloryFitProHealth.decodeLive(message.body());
        if (minute == null) return;
        long nowMs = System.currentTimeMillis();
        long raw = nowMs / 1000 - minute.epoch;
        long rounded = Math.round(raw / 900.0) * 900;
        // L'écart est un nombre rond de quarts d'heure (un fuseau) ; sinon ce n'est pas une mesure fraîche.
        if (Math.abs(raw - rounded) <= 120) clockSkew = rounded;
        health.merge(minute);
        int heart = GloryFitProHealth.heartRateOf(minute);
        if (heart >= 30 && heart <= 220) {
            liveHeart = heart;
            liveHeartAt = nowMs;
        }
        changed();
    }

    /** L'écart d'horloge à appliquer aux heures de la montre ; 0 tant qu'il n'est pas connu. */
    long skewOrZero() {
        return clockSkew == Long.MIN_VALUE ? 0 : clockSkew;
    }

    String sleepSummary() {
        if (sleep == null) return "pas encore lu";
        if (sleep.isEmpty()) return "aucun sommeil enregistré sur sept jours";
        int total = 0;
        int deep = 0;
        for (GloryFitProHealth.Sleep s : sleep) {
            if (s.stage >= 1 && s.stage <= 3) total += s.minutes;
            if (s.stage == 1) deep += s.minutes;
        }
        return sleep.size() + " phase(s) · " + heuresMinutes(total) + " dont " + heuresMinutes(deep) + " de profond";
    }

    // ------------------------------------------------------------------ écran

    String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append("Batterie : ").append(battery < 0 ? "pas encore lue" : battery + " %" + (charging ? " (en charge)" : ""));
        sb.append("\nLogiciel : ").append(firmware.isEmpty() ? "pas encore lu" : firmware);
        if (!model.isEmpty()) sb.append(" · modèle ").append(model);
        if (!hardware.isEmpty()) sb.append(" · matériel ").append(hardware);
        sb.append("\nAujourd'hui : ");
        if (steps < 0 && calories < 0 && distanceMeters < 0) sb.append("pas encore lu");
        else {
            sb.append(steps < 0 ? "?" : String.valueOf(steps)).append(" pas");
            if (calories >= 0) sb.append(" · ").append(calories).append(" kcal");
            if (distanceMeters >= 0) sb.append(" · ").append(distanceMeters).append(" m");
        }
        return sb.toString();
    }

    /** Les mesures de santé en quelques lignes, pour la carte « Santé ». */
    String healthSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("En direct : ");
        if (liveHeart < 0) sb.append("la montre n'a pas encore poussé de fréquence cardiaque");
        else sb.append("cœur ").append(liveHeart).append(" à ").append(clock.format(new Date(liveHeartAt)));
        HealthLog.Stats stats = health.stats();
        sb.append("\nLues : ");
        if (stats.count == 0) sb.append(healthReadAt == 0 ? "pas encore" : "aucune mesure dans la montre");
        else {
            sb.append(stats.count).append(" minute(s)");
            if (stats.heartMeasures > 0) {
                sb.append(" · cœur de ").append(stats.heartMin).append(" à ").append(stats.heartMax)
                        .append(", moyenne ").append(stats.heartAverage);
            }
            if (stats.steps > 0) sb.append(" · ").append(stats.steps).append(" pas");
        }
        sb.append("\nSommeil : ").append(sleepSummary());
        return sb.toString();
    }

    private static String heuresMinutes(int minutes) {
        if (minutes < 60) return minutes + " min";
        return (minutes / 60) + " h " + String.format(Locale.ROOT, "%02d", minutes % 60);
    }

    String journalText() {
        if (journal.isEmpty()) return "Rien pour l'instant.";
        StringBuilder sb = new StringBuilder();
        for (String line : journal) sb.append(line).append('\n');
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ petits outils

    private static String zoneLabel(int offsetMinutes) {
        int ahead = Math.abs(offsetMinutes);
        String label = "UTC" + (offsetMinutes < 0 ? "−" : "+") + (ahead / 60);
        return ahead % 60 == 0 ? label : label + " h " + (ahead % 60);
    }

    private void note(String line) {
        Log.i(TAG, line);
        journal.addFirst(clock.format(new Date()) + "  " + line);
        while (journal.size() > JOURNAL_MAX) journal.removeLast();
    }

    private void changed() {
        if (listener != null) listener.onWatchChanged();
        if (watcher != null) watcher.onWatchChanged();
    }

    private static UUID uuid16(int value) {
        return UUID.fromString(String.format(Locale.ROOT, "0000%04x-0000-1000-8000-00805f9b34fb", value));
    }
}
