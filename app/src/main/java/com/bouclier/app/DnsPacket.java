package com.bouclier.app;

import java.util.Arrays;

/** Requête DNS IPv4/UDP lue sur l'interface VPN, et fabrication des paquets réponse (sans dépendance Android). */
final class DnsPacket {
    static final int DNS_PORT = 53;

    final byte[] srcIp = new byte[4];
    final byte[] dstIp = new byte[4];
    int srcPort;
    /** Charge utile DNS de la requête. */
    byte[] dns;
    /** Nom demandé en minuscules, null si la question est illisible (requête relayée sans filtrage). */
    String name;
    private int questionEnd;

    private static int ipId;

    private DnsPacket() { }

    /** Analyse un paquet IP ; null si ce n'est pas une requête DNS IPv4/UDP exploitable. */
    static DnsPacket parse(byte[] p, int len) {
        if (len < 28 || ((p[0] >> 4) & 0x0F) != 4) return null;
        int ihl = (p[0] & 0x0F) * 4;
        int total = u16(p, 2);
        if (ihl < 20 || total > len || total < ihl + 8) return null;
        if ((p[9] & 0xFF) != 17) return null;          // UDP uniquement
        if ((u16(p, 6) & 0x3FFF) != 0) return null;     // fragment : ignoré
        if (u16(p, ihl + 2) != DNS_PORT) return null;
        int udpLen = u16(p, ihl + 4);
        if (udpLen < 8 + 12 || ihl + udpLen > total) return null;
        DnsPacket q = new DnsPacket();
        System.arraycopy(p, 12, q.srcIp, 0, 4);
        System.arraycopy(p, 16, q.dstIp, 0, 4);
        q.srcPort = u16(p, ihl);
        q.dns = Arrays.copyOfRange(p, ihl + 8, ihl + udpLen);
        q.readQuestion();
        return q;
    }

    private void readQuestion() {
        byte[] d = dns;
        if ((d[2] & 0x80) != 0 || ((d[2] >> 3) & 0x0F) != 0 || u16(d, 4) < 1) return; // réponse, opcode != QUERY, sans question
        StringBuilder sb = new StringBuilder();
        int i = 12;
        while (true) {
            if (i >= d.length) return;
            int l = d[i] & 0xFF;
            if (l == 0) {
                i++;
                break;
            }
            if (l > 63 || i + 1 + l > d.length) return;   // compression ou étiquette invalide
            if (sb.length() > 0) sb.append('.');
            for (int k = 1; k <= l; k++) {
                char c = (char) (d[i + k] & 0xFF);
                if (c >= 'A' && c <= 'Z') c = (char) (c + 32);
                sb.append(c);
            }
            i += 1 + l;
            if (sb.length() > 253) return;
        }
        if (i + 4 > d.length) return;
        questionEnd = i + 4;
        name = sb.toString();
    }

    /** Réponse DNS NXDOMAIN (domaine inexistant) reprenant la première question. */
    byte[] blockedResponse() {
        byte[] r = Arrays.copyOf(dns, questionEnd);
        r[2] = (byte) (0x80 | (dns[2] & 0x79));  // QR=1, opcode et RD conservés, AA et TC à 0
        r[3] = (byte) 0x83;                      // RA=1, RCODE=3 (NXDOMAIN)
        r[4] = 0;
        r[5] = 1;                                // une question
        for (int k = 6; k < 12; k++) r[k] = 0;   // aucune réponse, autorité ni additionnel
        return r;
    }

    /** Paquet IPv4/UDP qui renvoie la réponse au demandeur, depuis le faux serveur DNS. */
    byte[] responsePacket(byte[] payload, int payloadLen) {
        return ipv4Udp(dstIp, srcIp, DNS_PORT, srcPort, payload, payloadLen);
    }

    static byte[] ipv4Udp(byte[] from, byte[] to, int fromPort, int toPort, byte[] payload, int payloadLen) {
        int udpLen = 8 + payloadLen;
        int total = 20 + udpLen;
        byte[] p = new byte[total];
        p[0] = 0x45;
        put16(p, 2, total);
        put16(p, 4, nextId());
        put16(p, 6, 0x4000);   // ne pas fragmenter
        p[8] = 64;             // TTL
        p[9] = 17;             // UDP
        System.arraycopy(from, 0, p, 12, 4);
        System.arraycopy(to, 0, p, 16, 4);
        put16(p, 10, checksum(p, 0, 20, 0));
        put16(p, 20, fromPort);
        put16(p, 22, toPort);
        put16(p, 24, udpLen);
        System.arraycopy(payload, 0, p, 28, payloadLen);
        long pseudo = (long) u16(from, 0) + u16(from, 2) + u16(to, 0) + u16(to, 2) + 17 + udpLen;
        int c = checksum(p, 20, udpLen, pseudo);
        put16(p, 26, c == 0 ? 0xFFFF : c);
        return p;
    }

    /** Somme de contrôle Internet (RFC 1071). */
    static int checksum(byte[] b, int off, int len, long initial) {
        long sum = initial;
        int end = off + len;
        int i = off;
        for (; i + 1 < end; i += 2) sum += ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF);
        if (i < end) sum += (b[i] & 0xFF) << 8;
        while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
        return (int) (~sum) & 0xFFFF;
    }

    private static synchronized int nextId() {
        ipId = (ipId + 1) & 0xFFFF;
        return ipId;
    }

    static int u16(byte[] b, int o) {
        return ((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF);
    }

    static void put16(byte[] b, int o, int v) {
        b[o] = (byte) (v >> 8);
        b[o + 1] = (byte) v;
    }
}
