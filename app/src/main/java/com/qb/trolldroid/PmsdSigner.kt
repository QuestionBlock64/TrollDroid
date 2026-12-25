package com.qb.trolldroid

import android.content.Context
import com.android.apksig.ApkSigner
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import java.util.Locale
import java.util.Collections
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/** In-process APK signer, named pmsd inside TrollDroid. */
class PmsdSigner(context: Context) {
    private val identityFile = File(context.filesDir, "pmsd/identity.p12")
    private val password = "trolldroid-pmsd-local".toCharArray()

    fun isHealthy(): Boolean = runCatching {
        if (!identityFile.isFile || identityFile.length() == 0L) return false
        val store = KeyStore.getInstance("PKCS12")
        identityFile.inputStream().use { store.load(it, password) }
        val alias = Collections.list(store.aliases()).single()
        store.getKey(alias, password) != null && store.getCertificate(alias) is X509Certificate
    }.getOrDefault(false)

    fun initialize() {
        identityFile.parentFile?.mkdirs()
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair()
        val name = X500Name("CN=TrollDroid pmsd")
        val certificateSigner = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val certificateBuilder = X509v3CertificateBuilder(
            name,
            BigInteger(160, SecureRandom()).abs().add(BigInteger.ONE),
            Date(System.currentTimeMillis() - 60_000),
            Date(System.currentTimeMillis() + 1000L * 60 * 60 * 24 * 365 * 30),
            Locale.ROOT,
            name,
            SubjectPublicKeyInfo.getInstance(keyPair.public.encoded)
        )
        val certificate = JcaX509CertificateConverter().getCertificate(certificateBuilder.build(certificateSigner))
        val store = KeyStore.getInstance("PKCS12").apply {
            load(null, password)
            setKeyEntry("trolldroid", keyPair.private, password, arrayOf(certificate))
        }
        val temp = File(identityFile.parentFile, "identity.p12.tmp")
        temp.outputStream().use { store.store(it, password) }
        if (identityFile.exists()) check(identityFile.delete()) { "Unable to replace damaged pmsd identity" }
        check(temp.renameTo(identityFile)) { "Unable to persist pmsd signing identity" }
        check(isHealthy()) { "pmsd identity health check failed" }
    }

    fun sign(input: File, output: File) {
        check(isHealthy()) { "pmsd signing identity is missing or corrupted" }
        require(input.isFile) { "Input APK does not exist" }
        require(input.canonicalFile != output.canonicalFile) { "Signed APK output must be a different file" }
        val store = KeyStore.getInstance("PKCS12")
        identityFile.inputStream().use { store.load(it, password) }
        val certificate = store.getCertificate("trolldroid") as X509Certificate
        val privateKey = store.getKey("trolldroid", password) as java.security.PrivateKey
        output.parentFile?.mkdirs()
        ApkSigner.Builder(
            listOf(ApkSigner.SignerConfig.Builder("TrollDroid", privateKey, listOf(certificate)).build())
        ).setInputApk(input).setOutputApk(output)
            .setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(true)
            .build().sign()
    }

    companion object { const val VERSION = 1 }
}
