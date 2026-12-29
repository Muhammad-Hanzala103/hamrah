// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The flashlight beside the camera. Switching it needs no permission and takes no pictures. */
object Torch {
    private fun camera(manager: CameraManager): String? = try {
        manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (_: CameraAccessException) {
        null
    }

    fun isAvailable(context: Context) = camera(context.getSystemService(CameraManager::class.java)) != null

    /** Does nothing while another app uses the camera, and always ends switched off. */
    suspend fun blink(context: Context, times: Int) {
        val manager = context.getSystemService(CameraManager::class.java)
        val id = camera(manager) ?: return
        try {
            repeat(times) {
                manager.setTorchMode(id, true)
                delay(450)
                manager.setTorchMode(id, false)
                delay(350)
            }
        } catch (_: CameraAccessException) {
            // Busy; the reminder itself is what counts.
        } catch (_: IllegalArgumentException) {
            // The same, as some phones report it.
        } finally {
            withContext(NonCancellable) {
                try {
                    manager.setTorchMode(id, false)
                } catch (_: CameraAccessException) {
                } catch (_: IllegalArgumentException) {
                }
            }
        }
    }
}