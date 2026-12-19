package com.cinerestore.player.data

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.cinerestore.player.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaLibraryRepository(private val context: Context) {

    suspend fun loadDeviceVideos(resumePositions: Map<String, Long> = emptyMap()): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val videos = mutableListOf<VideoItem>()
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.DATE_ADDED
            )
            val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"
            try {
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                    val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        val name = cursor.getString(nameCol) ?: "Untitled Video"
                        val bucket = cursor.getString(bucketCol) ?: "Videos"
                        val duration = cursor.getLong(durCol).coerceAtLeast(0L)
                        val size = cursor.getLong(sizeCol).coerceAtLeast(0L)
                        val width = cursor.getInt(widthCol).coerceAtLeast(0)
                        val height = cursor.getInt(heightCol).coerceAtLeast(0)
                        val dateAdded = cursor.getLong(dateCol)

                        videos.add(
                            VideoItem(
                                id = id,
                                uri = contentUri,
                                title = name,
                                folderName = bucket,
                                durationMs = duration,
                                sizeBytes = size,
                                width = width,
                                height = height,
                                dateAddedSec = dateAdded,
                                lastPositionMs = resumePositions[contentUri.toString()] ?: 0L
                            )
                        )
                    }
                }
            } catch (_: SecurityException) {
                // Storage permission not granted yet; user can still use SAF file picker or Network Stream
            } catch (_: Exception) {
                // Graceful fallback
            }
            videos
        }
}
