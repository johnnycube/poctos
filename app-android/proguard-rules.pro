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
# implementations by class name, and the JCA creates them through their public constructor without arguments. Each class
# below is named alone: a family registers dozens of variants (other hashes, KDFs, modes, wrappings, PBE), and a pattern
# would keep every one of them with all they call. The ones named are those the TLS path asks for.

# Ed25519: the keys, certificates and signatures of Talos. X25519: the classical half of the key exchange. TLS asks for
# the X448 agreement to decide whether to offer the group; without it the ClientHello offers less.
-keep class org.bouncycastle.jcajce.provider.asymmetric.EdEC$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.edec.KeyFactorySpi$Ed25519,
            org.bouncycastle.jcajce.provider.asymmetric.edec.KeyFactorySpi$X25519,
            org.bouncycastle.jcajce.provider.asymmetric.edec.KeyPairGeneratorSpi$X25519,
            org.bouncycastle.jcajce.provider.asymmetric.edec.KeyAgreementSpi$X25519,
            org.bouncycastle.jcajce.provider.asymmetric.edec.KeyAgreementSpi$X448,
            org.bouncycastle.jcajce.provider.asymmetric.edec.SignatureSpi$Ed25519 { public <init>(); }

# ML-KEM: the post-quantum half of X25519MLKEM768, the key exchange Talos prefers. Without it the handshake falls back
# to X25519 alone. TLS offers a group only when it finds the general key pair generator and the key factory and the
# key generator of the group's parameter set: ML-KEM-768 for X25519MLKEM768 and SecP256r1MLKEM768, ML-KEM-1024 for
# SecP384r1MLKEM1024.
-keep class org.bouncycastle.jcajce.provider.asymmetric.MLKEM$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.mlkem.MLKEMKeyPairGeneratorSpi,
            org.bouncycastle.jcajce.provider.asymmetric.mlkem.MLKEMKeyFactorySpi$MLKEM768,
            org.bouncycastle.jcajce.provider.asymmetric.mlkem.MLKEMKeyFactorySpi$MLKEM1024,
            org.bouncycastle.jcajce.provider.asymmetric.mlkem.MLKEMKeyGeneratorSpi$MLKEM768,
            org.bouncycastle.jcajce.provider.asymmetric.mlkem.MLKEMKeyGeneratorSpi$MLKEM1024 { public <init>(); }

# ECDSA: client keys and CAs that are not Talos's own Ed25519; the NIST curves of the key exchange. TLS signs and
# verifies the handshake with the raw signature over its own hash ("NONEwithECDSA"); a certificate is verified with the
# hash of its issuer's curve, as Go signs: SHA-256, SHA-384 and SHA-512 for P-256, P-384 and P-521. Without the
# parameters TLS generates a key pair for every curve to see whether it can offer it.
-keep class org.bouncycastle.jcajce.provider.asymmetric.EC$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.ec.KeyFactorySpi$EC,
            org.bouncycastle.jcajce.provider.asymmetric.ec.KeyPairGeneratorSpi$EC,
            org.bouncycastle.jcajce.provider.asymmetric.ec.KeyAgreementSpi$DH,
            org.bouncycastle.jcajce.provider.asymmetric.ec.SignatureSpi$ecDSAnone,
            org.bouncycastle.jcajce.provider.asymmetric.ec.SignatureSpi$ecDSA256,
            org.bouncycastle.jcajce.provider.asymmetric.ec.SignatureSpi$ecDSA384,
            org.bouncycastle.jcajce.provider.asymmetric.ec.SignatureSpi$ecDSA512,
            org.bouncycastle.jcajce.provider.asymmetric.ec.AlgorithmParametersSpi { public <init>(); }

# RSA: client keys and CAs that are not Talos's own Ed25519. TLS 1.3 signs with RSA-PSS and asks for all three hashes
# before it offers them. Certificates of an RSA CA: siderolabs/crypto, which issues Talos's certificates, signs them with
# SHA-512 for an RSA CA (signatureAlgorithmForCA); Go and openssl sign with SHA-256 by default, `openssl -sha384` and
# Vault with SHA-384. The import checks the signature with Bouncy Castle alone, and refuses a certificate it cannot check.
-keep class org.bouncycastle.jcajce.provider.asymmetric.RSA$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.KeyFactorySpi,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.DigestSignatureSpi$SHA256,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.DigestSignatureSpi$SHA384,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.DigestSignatureSpi$SHA512,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.PSSSignatureSpi$SHA256withRSA,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.PSSSignatureSpi$SHA384withRSA,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.PSSSignatureSpi$SHA512withRSA,
            org.bouncycastle.jcajce.provider.asymmetric.rsa.AlgorithmParametersSpi$PSS { public <init>(); }

# X.509: the certificate parser that names Ed25519 keys as the TLS code expects.
-keep class org.bouncycastle.jcajce.provider.asymmetric.X509$Mappings,
            org.bouncycastle.jcajce.provider.asymmetric.x509.CertificateFactory { public <init>(); }

# SHA-2: the handshake hash and the HKDF (HMAC) of TLS 1.3, and the hashes of the signatures above. These families and
# the ciphers build the names they register from their own class name, so the outer class is kept with them.
-keep class org.bouncycastle.jcajce.provider.digest.SHA256,
            org.bouncycastle.jcajce.provider.digest.SHA256$Mappings,
            org.bouncycastle.jcajce.provider.digest.SHA256$Digest,
            org.bouncycastle.jcajce.provider.digest.SHA256$HashMac,
            org.bouncycastle.jcajce.provider.digest.SHA384,
            org.bouncycastle.jcajce.provider.digest.SHA384$Mappings,
            org.bouncycastle.jcajce.provider.digest.SHA384$Digest,
            org.bouncycastle.jcajce.provider.digest.SHA384$HashMac,
            org.bouncycastle.jcajce.provider.digest.SHA512,
            org.bouncycastle.jcajce.provider.digest.SHA512$Mappings,
            org.bouncycastle.jcajce.provider.digest.SHA512$Digest { public <init>(); }

# The ciphers of TLS 1.3. AES-GCM is "AES" in GCM mode, which the provider runs in its ECB class, with the GCM
# parameters. ChaCha20-Poly1305 for nodes without AES hardware, which TLS puts together from ChaCha20 and Poly1305.
-keep class org.bouncycastle.jcajce.provider.symmetric.AES,
            org.bouncycastle.jcajce.provider.symmetric.AES$Mappings,
            org.bouncycastle.jcajce.provider.symmetric.AES$ECB,
            org.bouncycastle.jcajce.provider.symmetric.AES$AlgParamsGCM,
            org.bouncycastle.jcajce.provider.symmetric.ChaCha,
            org.bouncycastle.jcajce.provider.symmetric.ChaCha$Mappings,
            org.bouncycastle.jcajce.provider.symmetric.ChaCha$Base7539,
            org.bouncycastle.jcajce.provider.symmetric.Poly1305,
            org.bouncycastle.jcajce.provider.symmetric.Poly1305$Mappings,
            org.bouncycastle.jcajce.provider.symmetric.Poly1305$Mac { public <init>(); }

# The path from the server's certificate to the cluster's CA, registered by name in the provider, and the store of the
# certificates the server sent. The provider registers the builder "_8" where java.security.cert.PKIXRevocationChecker
# exists: Android 7 and later (the app needs 11), every JVM. Without them the JSSE provider turns to the platform's own
# path builder and certificate store without a word, and another implementation decides whether a node's certificate is
# trusted.
-keep class org.bouncycastle.jce.provider.PKIXCertPathBuilderSpi_8,
            org.bouncycastle.jce.provider.CertStoreCollectionSpi { public <init>(...); }

# The JSSE provider creates the trust manager and the session it hands out by name, with their constructors, after it
# looked at the platform: "_7" where javax.net.ssl.X509ExtendedTrustManager exists, "_8" where ExtendedSSLSession has
# getRequestedServerNames, both Android 7 and later. Without them it hands out the ones that know no endpoint.
-keep class org.bouncycastle.jsse.provider.ExportX509TrustManager_7,
            org.bouncycastle.jsse.provider.ExportSSLSession_8 { <init>(...); }
