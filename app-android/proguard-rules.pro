# Release hygiene (as in pock8s, its security review finding 24): no android.util.Log call survives R8, so a stray
# debug line cannot leak a host name, a token or an object into logcat on a user's device.
# R8 drops a call only when its return value is unused, which is always the case for Log calls.
# Argument expressions without side effects (string templates) are removed with the call.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
    public static int println(...);
}

# Code guarded by Log.isLoggable(...) becomes dead and is removed with it.
-assumevalues class android.util.Log {
    public static boolean isLoggable(java.lang.String, int) return false;
}

# Bouncy Castle does the TLS 1.3 handshake with Ed25519 for talos-kmp and reads the certificates and keys of a talosconfig
# (data-talos). R8 follows what the code calls, so only what Bouncy Castle finds by class name at run time is kept here.
# A rule that is missing does not always crash: the provider skips an algorithm family it cannot load, and TLS then
# offers less without a word, or another implementation takes its place. So every class pattern below has a case in
# data-talos's MinifiedGatewayTest that fails without it; that test runs the gateway shrunk with this file. The minified
# check on an emulator is the proof on Android (docs/RELEASING.md).
#
# Bouncy Castle refers to classes that Android does not have, so R8 is told not to warn about it. okhttp's own rules say
# the same, whatever stands here: a Bouncy Castle artifact that does not fit the others is invisible at build time, and
# the two checks above are the guard.
-dontwarn org.bouncycastle.**

# The JCA provider loads the registration class of every algorithm family by name ("<family>$Mappings"). It registers the
# implementations by class name, and the JCA creates them through their public constructor without arguments.

# Ed25519: the keys, certificates and signatures of Talos. X25519: the classical half of the key exchange.
-keep class org.bouncycastle.jcajce.provider.asymmetric.EdEC$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.edec.KeyFactorySpi*,
            org.bouncycastle.jcajce.provider.asymmetric.edec.KeyPairGeneratorSpi*,
            org.bouncycastle.jcajce.provider.asymmetric.edec.KeyAgreementSpi*,
            org.bouncycastle.jcajce.provider.asymmetric.edec.SignatureSpi* { public <init>(); }

# ML-KEM: the post-quantum half of X25519MLKEM768, the key exchange Talos prefers. Without it the handshake falls back
# to X25519 alone.
-keep class org.bouncycastle.jcajce.provider.asymmetric.MLKEM$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.mlkem.MLKEM*Spi* { public <init>(); }

# ECDSA: client keys and CAs that are not Talos's own Ed25519; the NIST curves of the key exchange. Without the
# parameters TLS generates a key pair for every curve to see whether it can offer it.
-keep class org.bouncycastle.jcajce.provider.asymmetric.EC$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.ec.KeyFactorySpi*,
            org.bouncycastle.jcajce.provider.asymmetric.ec.KeyPairGeneratorSpi*,
            org.bouncycastle.jcajce.provider.asymmetric.ec.KeyAgreementSpi*,
            org.bouncycastle.jcajce.provider.asymmetric.ec.SignatureSpi*,
            org.bouncycastle.jcajce.provider.asymmetric.ec.AlgorithmParametersSpi* { public <init>(); }

# RSA: client keys and CAs that are not Talos's own Ed25519.
-keep class org.bouncycastle.jcajce.provider.asymmetric.RSA$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.KeyFactorySpi*,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.DigestSignatureSpi*,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.PSSSignatureSpi*,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.AlgorithmParametersSpi* { public <init>(); }

# X.509: the certificate parser that names Ed25519 keys as the TLS code expects.
-keep class org.bouncycastle.jcajce.provider.asymmetric.X509$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.x509.CertificateFactory { public <init>(); }

# SHA-2: the handshake hash and HKDF of TLS 1.3 and the signatures above. These families and the ciphers build the names
# they register from their own class name, so the outer class is kept with them.
-keep class org.bouncycastle.jcajce.provider.digest.SHA256, org.bouncycastle.jcajce.provider.digest.SHA256$*,
            org.bouncycastle.jcajce.provider.digest.SHA384, org.bouncycastle.jcajce.provider.digest.SHA384$*,
            org.bouncycastle.jcajce.provider.digest.SHA512, org.bouncycastle.jcajce.provider.digest.SHA512$* { public <init>(); }

# The ciphers of TLS 1.3: AES-GCM, and ChaCha20-Poly1305 for nodes without AES hardware.
-keep class org.bouncycastle.jcajce.provider.symmetric.AES, org.bouncycastle.jcajce.provider.symmetric.AES$*,
            org.bouncycastle.jcajce.provider.symmetric.ChaCha, org.bouncycastle.jcajce.provider.symmetric.ChaCha$*,
            org.bouncycastle.jcajce.provider.symmetric.Poly1305, org.bouncycastle.jcajce.provider.symmetric.Poly1305$* { public <init>(); }

# The path from the server's certificate to the cluster's CA, registered by name in the provider. Without them the JSSE
# provider turns to the platform's own path builder and certificate store without a word, and another implementation
# decides whether a node's certificate is trusted.
-keep class org.bouncycastle.jce.provider.PKIXCertPathBuilderSpi*,
            org.bouncycastle.jce.provider.CertStoreCollectionSpi { public <init>(...); }

# The JSSE provider picks the trust manager and the session it hands out for the platform's API level by name, with their
# constructors; without them it hands out the ones that know no endpoint.
-keep class org.bouncycastle.jsse.provider.ExportX509TrustManager_*,
            org.bouncycastle.jsse.provider.ExportSSLSession_* { <init>(...); }
