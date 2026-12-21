package com.yehorsk.medicalplatformbackend.common.domain.events.export

object ExportEventConstants {
    const val EXPORT_EXCHANGE = "export.events"

    /** A new export job was created: the worker renders it */
    const val EXPORT_REQUESTED = "export.requested"

    /** The PDF is stored and can be downloaded: notify the requester */
    const val EXPORT_READY = "export.ready"

    /** Rendering failed for good: notify the requester */
    const val EXPORT_FAILED = "export.failed"
}
