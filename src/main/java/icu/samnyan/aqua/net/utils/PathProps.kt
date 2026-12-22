package icu.samnyan.aqua.net.utils

import ext.*
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import ext.ensureEndingSlash
import ext.path
import jakarta.annotation.PostConstruct
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.resource.PathResourceResolver
import kotlin.io.path.createFile
import kotlin.io.path.exists

@Configuration
@ConfigurationProperties(prefix = "paths")
class PathProps {
    var mai2Plays: String = "data/upload/mai2/plays"
    var mai2Portrait: String = "data/upload/mai2/portrait"
    var aquaNetPortrait: String = "data/upload/net/portrait"
    var futariRecruitLog: String = "data/futari/recruit.log"
    var futariRelayInfo: String = "data/futari/relays.json"

    @PostConstruct
    fun init() {
        mai2Plays = mai2Plays.path().apply { toFile().mkdirs() }.toString()
        mai2Portrait = mai2Portrait.path().apply { toFile().mkdirs() }.toString()
        aquaNetPortrait = aquaNetPortrait.path().apply { toFile().mkdirs() }.toString()
        futariRecruitLog = futariRecruitLog.path().apply { toFile().parentFile.mkdirs() }.toString()
        futariRelayInfo = futariRelayInfo.path()
            .apply { toFile().parentFile.mkdirs() }
            .apply { if (!exists()) createFile() }.toString()
    }
}

/**
 * Picture types people may upload, with the extension they are stored under. SVG is left out on purpose: it can
 * contain scripts, which would run with the website's rights when somebody opens the picture's address.
 */
private val PICTURE_TYPES = mapOf("image/jpeg" to ".jpg", "image/png" to ".png", "image/gif" to ".gif", "image/webp" to ".webp")

/** The file extension for an uploaded picture, judged by its content. */
fun pictureExtension(bytes: ByteArray): String =
    PICTURE_TYPES[TIKA.detect(bytes)] ?: (400 - "Invalid file type: only JPG, PNG, GIF and WebP pictures are supported")

@Configuration
class UploadStatic(val paths: PathProps): WebMvcConfigurer {
    /** Uploaded files are only ever pictures. This also makes scripts in files stored before the type check harmless. */
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(object : HandlerInterceptor {
            override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
                response.setHeader("X-Content-Type-Options", "nosniff")
                response.setHeader("Content-Security-Policy", "default-src 'none'; img-src 'self' data:; style-src 'unsafe-inline'; sandbox")
                return true
            }
        }).addPathPatterns("/uploads/**")
    }

    override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
        println("Adding resource handlers")
        mapOf(
            "/uploads/net/portrait/**" to paths.aquaNetPortrait.ensureEndingSlash(),
            "/uploads/mai2/portrait/**" to paths.mai2Portrait.ensureEndingSlash(),
            "/uploads/mai2/plays/**" to paths.mai2Plays.ensureEndingSlash()
        ).forEach { (k, v) ->
            registry.addResourceHandler(k).addResourceLocations("file:$v")
                .setCachePeriod(10).resourceChain(true).addResolver(PathResourceResolver())
        }
    }
}