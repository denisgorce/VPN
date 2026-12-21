package com.bouclier.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.util.Log;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * VPN local sans serveur : seules les requêtes DNS adressées au faux serveur VPN_DNS entrent dans l'interface.
 * Domaine bloqué : réponse NXDOMAIN immédiate. Sinon : relais vers le serveur DNS choisi.
 * Le reste du trafic ne passe pas par l'appli.
 */
public class FilterVpnService extends VpnService {
    static final String ACTION_START = "com.bouclier.app.START";
    static final String ACTION_STOP = "com.bouclier.app.STOP";
    static final String ACTION_RESTART = "com.bouclier.app.RESTART";
    /** Exclues du VPN en mode compatibilité Android Auto : Android Auto, services Google (liaison voiture), Maps, Waze. */
    static final String[] AUTO_PACKAGES = {
            "com.google.android.projection.gearhead",
            "com.google.android.gms",
            "com.google.android.apps.maps",
            "com.waze" };
    /** Plage TEST-NET-1 (RFC 5737) : jamais utilisée sur un vrai réseau. */
    static final String VPN_ADDRESS = "192.0.2.1";
    static final String VPN_DNS = "192.0.2.2";

    private static final String TAG = "Bouclier";
    private static final String CHANNEL = "filtre";
    private static final int NOTIF_ID = 1;
    private static final long UPDATE_CHECK_MS = 6 * 3600 * 1000L;

    private static volatile boolean running;
    /** Filtre suspendu le temps d'une connexion Android Auto (le service reste actif et reprend seul). */
    private static volatile boolean paused;
    private static final Uri CAR_CONNECTION = Uri.parse("content://androidx.car.app.connection");

    private final Object writeLock = new Object();
    private Handler main;
    private ParcelFileDescriptor tun;
    private volatile FileOutputStream tunOut;
    private FileDescriptor stopRead;
    private FileDescriptor stopWrite;
    private Thread worker;
    private volatile ThreadPoolExecutor pool;
    private long lastNotifCount = -1;

    static boolean isRunning() {
        return running;
    }

    static boolean isPaused() {
        return paused;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        main = new Handler(Looper.getMainLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            Prefs.setEnabled(this, false);
            stopVpn();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_RESTART.equals(action)) { // réglage modifié : réapplication à chaud
            if (worker == null) {
                stopSelf();
                return START_NOT_STICKY;
            }
            stopVpn();
        }
        // action null : relance par Android après arrêt du processus (seulement si le filtre était actif)
        if (action == null && !Prefs.enabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!startVpn()) {
            Prefs.setEnabled(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        Prefs.setEnabled(this, true);
        return START_STICKY;
    }

    /** Autorisation retirée ou autre VPN activé. */
    @Override
    public void onRevoke() {
        Prefs.setEnabled(this, false);
        stopVpn();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        stopVpn();
        super.onDestroy();
    }

    private synchronized boolean startVpn() {
        if (worker != null) return true;
        if (VpnService.prepare(this) != null) return false; // autorisation VPN absente
        FileInputStream in;
        try {
            Builder b = new Builder()
                    .setSession(getString(R.string.app_name))
                    .addAddress(VPN_ADDRESS, 24)
                    .addDnsServer(VPN_DNS)
                    .addRoute(VPN_DNS, 32)                 // seul le faux DNS est routé dans le VPN
                    .allowFamily(OsConstants.AF_INET6)     // IPv6 hors VPN, non bloqué
                    .setConfigureIntent(openAppIntent());
            try {
                b.addDisallowedApplication(getPackageName()); // l'appli elle-même passe hors VPN
            } catch (PackageManager.NameNotFoundException ignored) {
            }
            if (Prefs.autoCompat(this)) {
                for (String pkg : AUTO_PACKAGES) {
                    try {
                        b.addDisallowedApplication(pkg);
                    } catch (PackageManager.NameNotFoundException ignored) { // appli non installée
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 29) b.setMetered(false); // hérite du réseau réel (Wi-Fi non limité)
            tun = b.establish();
            if (tun == null) return false;
            FileDescriptor[] pipe = Os.pipe();
            stopRead = pipe[0];
            stopWrite = pipe[1];
            in = new FileInputStream(tun.getFileDescriptor());
            tunOut = new FileOutputStream(tun.getFileDescriptor());
        } catch (Exception e) {
            Log.e(TAG, "Démarrage du VPN impossible", e);
            closeAll();
            return false;
        }
        ThreadPoolExecutor p = new ThreadPoolExecutor(16, 16, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(256), new ThreadPoolExecutor.DiscardOldestPolicy());
        p.allowCoreThreadTimeOut(true);
        pool = p;
        QueryLog.resetCounters();
        Doh.resume();
        running = true;
        worker = new Thread(new TunLoop(in, tun.getFileDescriptor(), stopRead), "bouclier-tun");
        worker.start();
        Blocklist.ensureLoaded(this);
        ListUpdater.updateIfStale(this);
        paused = false;
        goForeground();
        main.removeCallbacks(notifRefresh);
        main.postDelayed(notifRefresh, 30000);
        main.removeCallbacks(carPoll);
        main.postDelayed(carPoll, 3000);
        return true;
    }

    /** Arrêt complet : tunnel, surveillance Android Auto et notification. */
    private synchronized void stopVpn() {
        paused = false;
        if (main != null) main.removeCallbacks(carPoll);
        stopTunnel();
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (Exception ignored) {
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIF_ID);
    }

    /** Ferme seulement le tunnel VPN (le service et sa notification restent). */
    private synchronized void stopTunnel() {
        running = false;
        if (main != null) main.removeCallbacks(notifRefresh);
        if (stopWrite != null) {
            try {
                Os.close(stopWrite); // réveille la boucle de lecture
            } catch (ErrnoException ignored) {
            }
            stopWrite = null;
        }
        Thread w = worker;
        worker = null;
        if (w != null) {
            try {
                w.join(2000);
            } catch (InterruptedException ignored) {
            }
        }
        ThreadPoolExecutor p = pool;
        pool = null;
        if (p != null) p.shutdownNow();
        closeAll();
    }

    // ---------- Pause automatique pendant Android Auto ----------

    /** État publié par Android Auto (API officielle CarConnection) : 0 = pas de voiture. */
    static boolean carConnected(android.content.Context c) {
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(CAR_CONNECTION, new String[] { "CarConnectionState" }, null, null, null);
            if (cur == null || !cur.moveToFirst()) return false;
            int i = cur.getColumnIndex("CarConnectionState");
            return i >= 0 && cur.getInt(i) != 0;
        } catch (Exception e) {
            return false; // Android Auto absent
        } finally {
            if (cur != null) cur.close();
        }
    }

    private final Runnable carPoll = new Runnable() {
        @Override
        public void run() {
            boolean car = Prefs.autoPause(FilterVpnService.this) && carConnected(FilterVpnService.this);
            if (car && running) {
                stopTunnel();
                paused = true;
                refreshNotification();
            } else if (!car && paused) {
                if (!startVpn()) { // autorisation perdue entre-temps
                    Prefs.setEnabled(FilterVpnService.this, false);
                    stopVpn();
                    stopSelf();
                    return;
                }
            }
            if (running || paused) main.postDelayed(this, paused ? 3000 : 5000);
        }
    };

    private void refreshNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        try {
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Exception ignored) {
        }
    }

    private void closeAll() {
        if (stopWrite != null) {
            try {
                Os.close(stopWrite);
            } catch (ErrnoException ignored) {
            }
            stopWrite = null;
        }
        if (stopRead != null) {
            try {
                Os.close(stopRead);
            } catch (ErrnoException ignored) {
            }
            stopRead = null;
        }
        tunOut = null;
        if (tun != null) {
            try {
                tun.close();
            } catch (IOException ignored) {
            }
            tun = null;
        }
    }

    /** Lit les paquets de l'interface VPN ; s'arrête quand le tube stopWrite est fermé. */
    private final class TunLoop implements Runnable {
        private final FileInputStream in;
        private final FileDescriptor tunFd;
        private final FileDescriptor stopFd;
        private long lastUpdateCheck = SystemClock.elapsedRealtime();

        TunLoop(FileInputStream in, FileDescriptor tunFd, FileDescriptor stopFd) {
            this.in = in;
            this.tunFd = tunFd;
            this.stopFd = stopFd;
        }

        @Override
        public void run() {
            StructPollfd pTun = new StructPollfd();
            pTun.fd = tunFd;
            pTun.events = (short) OsConstants.POLLIN;
            StructPollfd pStop = new StructPollfd();
            pStop.fd = stopFd;
            pStop.events = (short) OsConstants.POLLIN;
            StructPollfd[] fds = { pTun, pStop };
            byte[] buf = new byte[32767];
            try {
                while (running) {
                    pTun.revents = 0;
                    pStop.revents = 0;
                    try {
                        Os.poll(fds, -1);
                    } catch (ErrnoException e) {
                        if (e.errno == OsConstants.EINTR) continue;
                        throw e;
                    }
                    if (pStop.revents != 0) break;
                    if ((pTun.revents & OsConstants.POLLIN) != 0) {
                        int n = in.read(buf);
                        if (n > 0) handlePacket(buf, n);
                    } else if (pTun.revents != 0) {
                        break; // interface fermée ou en erreur
                    }
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastUpdateCheck > UPDATE_CHECK_MS) {
                        lastUpdateCheck = now;
                        ListUpdater.updateIfStale(FilterVpnService.this);
                    }
                }
            } catch (Exception e) {
                if (running) Log.w(TAG, "Boucle VPN interrompue", e);
            }
            if (running) {
                main.post(() -> {
                    if (running) {
                        Prefs.setEnabled(FilterVpnService.this, false);
                        stopVpn();
                        stopSelf();
                    }
                });
            }
        }
    }

    private void handlePacket(byte[] buf, int len) {
        final DnsPacket q = DnsPacket.parse(buf, len);
        if (q == null) return;
        if (q.name != null) {
            boolean blocked = Blocklist.isBlocked(q.name);
            QueryLog.record(q.name, blocked);
            if (blocked) {
                byte[] r = q.blockedResponse();
                writeTun(q.responsePacket(r, r.length));
                return;
            }
        }
        ThreadPoolExecutor p = pool;
        if (p == null) return;
        try {
            p.execute(() -> forward(q));
        } catch (RejectedExecutionException ignored) {
        }
    }

    /** Relaie la requête : DNS chiffré (HTTPS 443) si choisi et disponible, sinon DNS du réseau (UDP 53). */
    private void forward(DnsPacket q) {
        byte[] r = null;
        String doh = Upstream.dohUrl(this);
        if (doh != null && Doh.available()) r = Doh.query(doh, q.dns);
        if (r == null) r = udp(q);
        if (r != null && r.length >= 12 && r[0] == q.dns[0] && r[1] == q.dns[1]) writeTun(q.responsePacket(r, r.length));
    }

    private byte[] udp(DnsPacket q) {
        InetAddress upstream = Upstream.udpServer(this);
        if (upstream == null) return null;
        DatagramSocket s = null;
        try {
            s = new DatagramSocket();
            protect(s);
            s.setSoTimeout(5000);
            s.connect(upstream, DnsPacket.DNS_PORT);
            s.send(new DatagramPacket(q.dns, q.dns.length));
            byte[] rb = new byte[8192];
            DatagramPacket rp = new DatagramPacket(rb, rb.length);
            s.receive(rp);
            return java.util.Arrays.copyOf(rb, rp.getLength());
        } catch (SocketTimeoutException e) {
            Upstream.invalidate(); // réseau changé : DNS du réseau à relire
        } catch (IOException ignored) {
        } finally {
            if (s != null) s.close();
        }
        return null;
    }

    private void writeTun(byte[] packet) {
        FileOutputStream out = tunOut;
        if (out == null) return;
        synchronized (writeLock) {
            try {
                out.write(packet);
            } catch (IOException ignored) {
            }
        }
    }

    // ---------- Notification ----------

    private final Runnable notifRefresh = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            long blocked = QueryLog.blocked();
            if (blocked != lastNotifCount) {
                lastNotifCount = blocked;
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                try {
                    if (nm != null) nm.notify(NOTIF_ID, buildNotification());
                } catch (Exception ignored) {
                }
            }
            main.postDelayed(this, 30000);
        }
    };

    /** Service de premier plan : garde le filtre actif en veille. Refus toléré (le VPN reste lié au système). */
    private void goForeground() {
        try {
            Notification n = buildNotification();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            Log.w(TAG, "Premier plan refusé", e);
        }
    }

    private Notification buildNotification() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.notif_channel),
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        }
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, FilterVpnService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return b.setSmallIcon(R.drawable.ic_stat_shield)
                .setContentTitle(getString(paused ? R.string.notif_title_paused : R.string.notif_title))
                .setContentText(paused ? getString(R.string.notif_text_paused)
                        : getString(R.string.notif_text, Prefs.formatCount(QueryLog.blocked())))
                .setContentIntent(openAppIntent())
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_stat_shield), getString(R.string.notif_stop), stop).build())
                .build();
    }

    private PendingIntent openAppIntent() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
