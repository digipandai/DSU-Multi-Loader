package com.digipandai.dsumultiloader

import android.content.Context
import android.os.Build
import android.sun.misc.BASE64Encoder
import android.sun.security.provider.X509Factory
import android.sun.security.x509.*
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.LocalServices
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

class LocalAdbManager private constructor(context: Context) : AbsAdbConnectionManager() {
    private var mPrivateKey: PrivateKey
    private var mCertificate: Certificate

    init {
        api = Build.VERSION.SDK_INT
        val privFile = File(context.filesDir, "adb_priv.key")
        val certFile = File(context.filesDir, "adb_cert.pem")
        if (privFile.exists() && certFile.exists()) {
            val keyBytes = privFile.readBytes()
            mPrivateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyBytes))
            FileInputStream(certFile).use { fis ->
                mCertificate = CertificateFactory.getInstance("X.509").generateCertificate(fis)
            }
        } else {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048, SecureRandom.getInstance("SHA1PRNG"))
            val kp = kpg.generateKeyPair()
            mPrivateKey = kp.private

            val subject = "CN=DSUMultiLoader"
            val notBefore = Date(System.currentTimeMillis() - 86400_000L)
            val notAfter = Date(System.currentTimeMillis() + 3650L * 86400_000L)
            val certInfo = X509CertInfo().apply {
                set(X509CertInfo.VERSION, CertificateVersion(CertificateVersion.V3))
                set(X509CertInfo.SERIAL_NUMBER, CertificateSerialNumber(BigInteger(64, SecureRandom())))
                set(X509CertInfo.ALGORITHM_ID, CertificateAlgorithmId(AlgorithmId.get("SHA512withRSA")))
                set(X509CertInfo.SUBJECT, CertificateSubjectName(X500Name(subject)))
                set(X509CertInfo.ISSUER, CertificateIssuerName(X500Name(subject)))
                set(X509CertInfo.KEY, CertificateX509Key(kp.public))
                set(X509CertInfo.VALIDITY, CertificateValidity(notBefore, notAfter))
            }
            val signed = X509CertImpl(certInfo)
            signed.sign(mPrivateKey, "SHA512withRSA")
            mCertificate = signed

            FileOutputStream(privFile).use { it.write(mPrivateKey.encoded) }
            val pem = buildString {
                append(X509Factory.BEGIN_CERT).append("\n")
                append(BASE64Encoder().encode(mCertificate.encoded)).append("\n")
                append(X509Factory.END_CERT).append("\n")
            }
            certFile.writeText(pem)
        }
    }

    override fun getPrivateKey(): PrivateKey = mPrivateKey
    override fun getCertificate(): Certificate = mCertificate
    override fun getDeviceName(): String = "DSUMultiLoader"

    fun execShell(context: Context, command: String, timeoutMs: Long = 10_000L): CommandResult {
        val firstTry = execShellInternal(command, timeoutMs)
        if (firstTry.success) return firstTry

        // Auto-heal stale Wireless ADB socket once
        return try {
            try { disconnect() } catch (_: Throwable) {}
            val reconnected = autoConnect(context, 4000)
            if (reconnected) {
                execShellInternal(command, timeoutMs)
            } else {
                firstTry
            }
        } catch (_: Throwable) {
            firstTry
        }
    }

    private fun execShellInternal(command: String, timeoutMs: Long): CommandResult {
        if (!isConnected) {
            return CommandResult(false, "Wireless ADB belum terhubung")
        }
        val marker = "__DSU_DONE_9921__"
        var stream: io.github.muntashirakon.adb.AdbStream? = null
        val watchdog = java.util.Timer(true)
        return try {
            stream = openStream(LocalServices.SHELL)
            val s = stream
            var timedOut = false
            watchdog.schedule(object : java.util.TimerTask() {
                override fun run() {
                    timedOut = true
                    try { s.close() } catch (_: Throwable) {}
                }
            }, timeoutMs)

            val outStream = s.openOutputStream()
            val payload = "$command 2>&1; printf '%s%s\\n' __DSU_DONE_ 9921__\nexit\n"
            outStream.write(payload.toByteArray(Charsets.UTF_8))
            outStream.flush()

            val reader = BufferedReader(InputStreamReader(s.openInputStream()))
            val sb = StringBuilder()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.trim() == marker) break
                val clean = line.trim()
                if (clean.isNotEmpty() && !clean.contains("printf '%s%s") && clean != "exit") {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(clean)
                }
            }
            watchdog.cancel()
            try { s.close() } catch (_: Throwable) {}

            if (timedOut) {
                CommandResult(false, "Wireless ADB timeout (${timeoutMs / 1000}s)")
            } else {
                CommandResult(true, sb.toString().ifEmpty { "OK" })
            }
        } catch (e: Throwable) {
            watchdog.cancel()
            try { stream?.close() } catch (_: Throwable) {}
            CommandResult(false, "Wireless ADB error: ${e.message}")
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: LocalAdbManager? = null

        fun getInstance(context: Context): LocalAdbManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: LocalAdbManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
