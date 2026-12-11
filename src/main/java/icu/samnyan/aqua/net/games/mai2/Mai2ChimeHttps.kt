package icu.samnyan.aqua.net.games.mai2

import ext.logger
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.eclipse.jetty.http.HttpVersion
import org.eclipse.jetty.server.*
import org.eclipse.jetty.util.ssl.SslContextFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.io.File
import java.security.KeyFactory
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/**
 * The HTTPS port the SDGB cabinet's chime library connects to (https://ai.sys-allnet.cn/, https://ai.sys-all.cn/),
 * served by AquaDX itself so no separate proxy is needed. The cabinet checks the certificate: it must cover both
 * names and be signed by a CA installed in the cabinet's trusted root store.
 */
@Configuration
@ConfigurationProperties(prefix = "chime.https")
class ChimeHttpsProps {
    var enable: Boolean = false
    var port: Int = 443
    /** PEM: the server certificate followed by the CA certificate. */
    var cert: String = "config/chime/server-fullchain.crt"
    /** PEM, PKCS#8 ("BEGIN PRIVATE KEY"). */
    var key: String = "config/chime/server.key"
}

@Component
class Mai2ChimeHttps(private val props: ChimeHttpsProps) {
    private val log = logger()

    /** The HTTPS connector for [server], or null when it is switched off or the certificate cannot be loaded. */
    fun connector(server: Server): Connector? {
        if (!props.enable) return null
        val keyStore = try { keyStore() } catch (e: Exception) {
            log.error("Chime HTTPS disabled: cannot load ${props.cert} / ${props.key}: ${e.message}")
            return null
        }
        val ssl = SslContextFactory.Server().apply {
            this.keyStore = keyStore
            keyStorePassword = PASSWORD
            isSniRequired = false
        }
        log.info("Chime HTTPS (SDGB QR login) on port ${props.port}")
        return ServerConnector(server,
            SslConnectionFactory(ssl, HttpVersion.HTTP_1_1.asString()),
            HttpConnectionFactory(HttpConfiguration().apply {
                addCustomizer(SecureRequestCustomizer().apply { isSniHostCheck = false })
            })
        ).apply { port = props.port }
    }

    fun isChimePort(port: Int) = props.enable && port == props.port

    private fun pemBlocks(text: String, type: String) =
        Regex("-----BEGIN $type-----([^-]+)-----END $type-----").findAll(text)
            .map { Base64.getMimeDecoder().decode(it.groupValues[1]) }.toList()

    private fun keyStore(): KeyStore {
        val certs = CertificateFactory.getInstance("X.509").generateCertificates(File(props.cert).inputStream()).toTypedArray()
        if (certs.isEmpty()) error("no certificate")
        val der = pemBlocks(File(props.key).readText(), "PRIVATE KEY").firstOrNull()
            ?: error("the key must be PKCS#8 (BEGIN PRIVATE KEY); convert it with: openssl pkcs8 -topk8 -nocrypt")
        val key = listOf("RSA", "EC").firstNotNullOfOrNull { alg ->
            try { KeyFactory.getInstance(alg).generatePrivate(PKCS8EncodedKeySpec(der)) } catch (_: Exception) { null }
        } ?: error("unsupported private key")
        return KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("chime", key, PASSWORD.toCharArray(), certs)
        }
    }

    companion object {
        private const val PASSWORD = "chime"
        /** The only paths the chime port answers. */
        val PATHS = listOf("/wc_aime/api/", "/qrcode/api/")
    }
}

/** On the chime port, everything but the chime API is hidden. */
@Component
class Mai2ChimePortFilter(private val chime: Mai2ChimeHttps) : OncePerRequestFilter() {
    override fun shouldNotFilter(req: HttpServletRequest) = !chime.isChimePort(req.localPort)

    override fun doFilterInternal(req: HttpServletRequest, resp: HttpServletResponse, chain: FilterChain) {
        if (Mai2ChimeHttps.PATHS.any { req.requestURI.startsWith(it) }) chain.doFilter(req, resp)
        else resp.sendError(404)
    }
}
