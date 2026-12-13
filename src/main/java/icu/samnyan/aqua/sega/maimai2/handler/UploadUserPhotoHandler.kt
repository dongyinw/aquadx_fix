package icu.samnyan.aqua.sega.maimai2.handler

import ext.*
import icu.samnyan.aqua.sega.general.BaseHandler
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2UserPhoto
import icu.samnyan.aqua.sega.util.BasicMapper
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.time.LocalDateTime
import java.util.*

@Component("Maimai2UploadUserPhotoHandler")
class UploadUserPhotoHandler(
    private val mapper: BasicMapper,
    /**
     * Parts of 10 KB one photo may have. Not the portrait's divMaxLength: portraits are small, but cabinets send
     * photos as JPEG with quality 100, which is far more than its 32 parts.
     */
    @param:Value("\${game.maimai2.userPhoto.photoDivMaxLength:1024}") private val divMaxLength: Int,
) : BaseHandler {

    override fun handle(request: Map<String, Any>): String {
        // Maimai DX sends split base64 data for one jpeg image.
        // So, make a temp file and keep append bytes until last part received.
        // If finished, rename it to other name so user can keep save multiple scorecards in a single day.
        val up = parsing { mapper.convert(request["userPhoto"]!!, Mai2UserPhoto::class.java) }

        if (up.divLength > divMaxLength || up.divNumber !in 0 until up.divLength) {
            logger.warn("Rejected photo part ${up.divNumber} of ${up.divLength} from user ${up.userId}")
            return """{"returnCode":-1,"apiName":"com.sega.maimai2servlet.api.UploadUserPhotoApi"}"""
        }

        try {
            val tmpFile = tmpDir / "${up.userId}-${up.trackNo}.tmp"

            // A rest of an upload that was cut off must not end up in this photo.
            if (up.divNumber == 0) Files.deleteIfExists(tmpFile)
            Files.write(tmpFile, Base64.getDecoder().decode(up.divData), CREATE, APPEND)

            if (up.divNumber == (up.divLength - 1))
                Files.move(tmpFile, uploadDir / fileName(up.userId, LocalDateTime.now()), REPLACE_EXISTING)
        } catch (e: IOException) {
            logger.error("Result: User photo save failed", e)
        }

        logger.info("Result: User photo saved")

        return """{"returnCode":1,"apiName":"com.sega.maimai2servlet.api.UploadUserPhotoApi"}"""
    }

    companion object {
        private val logger = logger()

        /**
         * No colons, which Windows does not allow. The nanoseconds keep photos of the same second apart, and the
         * photo's public address (a hash of this name) hard to guess.
         */
        fun fileName(userId: Long, time: LocalDateTime) = "$userId-${time.urlSafeStr()}-${"%09d".format(time.nano)}.jpg"

        val tmpDir = "data/tmp".path().apply { toFile().mkdirs() }
        val uploadDir = "data/upload/mai2/plays".path().apply { toFile().mkdirs() }
    }
}
