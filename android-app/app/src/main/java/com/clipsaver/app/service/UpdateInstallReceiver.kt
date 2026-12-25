package com.clipsaver.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class InstallResultEvent(
    val status: Int,
    val statusName: String,
    val message: String
)

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val rawMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirmIntent != null) {
                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching {
                    context.startActivity(confirmIntent)
                }.onFailure { err ->
                    _installEvents.tryEmit(
                        InstallResultEvent(
                            status = PackageInstaller.STATUS_FAILURE,
                            statusName = "failed",
                            message = "No se pudo abrir la confirmación de instalación: ${err.message.orEmpty()}"
                        )
                    )
                }
            } else {
                _installEvents.tryEmit(
                    InstallResultEvent(
                        status = PackageInstaller.STATUS_FAILURE,
                        statusName = "failed",
                        message = "Android no proporcionó el diálogo de confirmación."
                    )
                )
            }
            return
        }

        val (statusName, message) = when (status) {
            PackageInstaller.STATUS_SUCCESS -> "success" to "Actualización instalada correctamente."
            PackageInstaller.STATUS_FAILURE_ABORTED ->
                "cancelled" to rawMessage.ifBlank { "Instalación cancelada por el usuario." }
            else ->
                "failed" to rawMessage.ifBlank {
                    "Android no pudo completar la instalación. Puedes guardar el APK en Descargas e instalarlo desde Archivos."
                }
        }
        _installEvents.tryEmit(
            InstallResultEvent(
                status = status,
                statusName = statusName,
                message = message
            )
        )
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "com.clipsaver.app.ACTION_INSTALL_RESULT"

        private val _installEvents = MutableSharedFlow<InstallResultEvent>(extraBufferCapacity = 4)
        val installEvents: SharedFlow<InstallResultEvent> = _installEvents.asSharedFlow()
    }
}
