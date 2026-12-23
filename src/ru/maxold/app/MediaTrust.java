package ru.maxold.app;

import android.content.Context;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.*;
import java.util.List;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/** Дополнительные цепочки только для HTTPS-медиа. Имя узла проверяет MaxTls. */
final class MediaTrust {
    private static volatile MediaTrust instance;
    private final X509TrustManager bundled, system;
    private final java.util.List<X509Certificate> anchors = new java.util.ArrayList<X509Certificate>();

    private MediaTrust(Context context, List<X509Certificate> roots) throws Exception {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null,null);
        int i = 0;
        anchors.addAll(roots);
        for (String file : new String[]{"media-isrg-x2.ca","media-root-ye.ca",
                "media-harica-ecc.ca","media-harica-rsa.ca"}) {
            X509Certificate root = read(context,file);
            if (root != null) anchors.add(root);
        }
        for (X509Certificate root : anchors) store.setCertificateEntry("oldmax" + i++,root);
        bundled = manager(store);
        system = manager(null);
    }

    private static X509Certificate read(Context context,String file) {
        try {
            InputStream in = context.getAssets().open(file);
            try { return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in); }
            finally { in.close(); }
        } catch (Exception unsupported) {
            android.util.Log.w("OldMax","Не удалось прочитать сертификат " + file);
            return null;
        }
    }

    private static X509TrustManager manager(KeyStore store) throws Exception {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        for (TrustManager tm : factory.getTrustManagers())
            if (tm instanceof X509TrustManager) return (X509TrustManager)tm;
        throw new CertificateException("Нет системной проверки сертификатов");
    }

    static void check(Context context, X509Certificate[] chain, List<X509Certificate> roots) throws Exception {
        if (chain.length == 0) throw new CertificateException("Нет сертификата сервера");
        chain[0].checkValidity();
        MediaTrust trust = instance;
        if (trust == null) synchronized (MediaTrust.class) {
            if (instance == null) instance = new MediaTrust(context,roots);
            trust = instance;
        }
        String auth = chain[0].getPublicKey().getAlgorithm();
        if ("EC".equalsIgnoreCase(auth)) auth = "ECDHE_ECDSA";
        try {
            trust.system.checkServerTrusted(chain,auth);
            return;
        } catch (CertificateException notSystem) { }
        // Старые TrustManager не всегда строят путь при двух версиях одного корня.
        // Проверяем цепочку до локального якоря, без присланных сервером копий корня.
        for (int i = 1; i < chain.length; i++) for (X509Certificate root : trust.anchors) {
            if (chain[i].getSubjectX500Principal().equals(root.getSubjectX500Principal())
                    && java.util.Arrays.equals(chain[i].getPublicKey().getEncoded(),root.getPublicKey().getEncoded())) {
                trust.bundled.checkServerTrusted(java.util.Arrays.copyOf(chain,i),auth);
                return;
            }
        }
        trust.bundled.checkServerTrusted(chain,auth);
    }
}
