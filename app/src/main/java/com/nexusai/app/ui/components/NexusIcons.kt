package com.nexusai.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** One-color line icons drawn for Nexus. Every icon uses the same 1.8 stroke and round joins. */
object NexusIcons {

    private fun icon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block,
            )
        }.build()

    /** The Nexus mark: an N drawn with three strokes. */
    val Mark: ImageVector = icon("Mark") {
        moveTo(6f, 18f); lineTo(6f, 6f); lineTo(18f, 18f); lineTo(18f, 6f)
    }

    val Chat: ImageVector = icon("Chat") {
        moveTo(4f, 4.5f); lineTo(20f, 4.5f); lineTo(20f, 16.5f); lineTo(12f, 16.5f)
        lineTo(8f, 20.5f); lineTo(8f, 16.5f); lineTo(4f, 16.5f); close()
    }

    val History: ImageVector = icon("History") {
        moveTo(12f, 3f); arcTo(9f, 9f, 0f, true, true, 12f, 21f)
        arcTo(9f, 9f, 0f, true, true, 12f, 3f); close()
        moveTo(12f, 7.5f); lineTo(12f, 12f); lineTo(15.5f, 14f)
    }

    val Models: ImageVector = icon("Models") {
        moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close()
        moveTo(9.5f, 9.5f); lineTo(14.5f, 9.5f); lineTo(14.5f, 14.5f); lineTo(9.5f, 14.5f); close()
        moveTo(9f, 3f); lineTo(9f, 6f); moveTo(15f, 3f); lineTo(15f, 6f)
        moveTo(9f, 18f); lineTo(9f, 21f); moveTo(15f, 18f); lineTo(15f, 21f)
        moveTo(3f, 9f); lineTo(6f, 9f); moveTo(3f, 15f); lineTo(6f, 15f)
        moveTo(18f, 9f); lineTo(21f, 9f); moveTo(18f, 15f); lineTo(21f, 15f)
    }

    val Settings: ImageVector = icon("Settings") {
        moveTo(3f, 6f); lineTo(21f, 6f); moveTo(9f, 3.5f); lineTo(9f, 8.5f)
        moveTo(3f, 12f); lineTo(21f, 12f); moveTo(15f, 9.5f); lineTo(15f, 14.5f)
        moveTo(3f, 18f); lineTo(21f, 18f); moveTo(7f, 15.5f); lineTo(7f, 20.5f)
    }

    val Send: ImageVector = icon("Send") {
        moveTo(12f, 19.5f); lineTo(12f, 5f); moveTo(6f, 11f); lineTo(12f, 5f); lineTo(18f, 11f)
    }

    val Stop: ImageVector = icon("Stop") {
        moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
    }

    val Copy: ImageVector = icon("Copy") {
        moveTo(9f, 9f); lineTo(20f, 9f); lineTo(20f, 20f); lineTo(9f, 20f); close()
        moveTo(15f, 9f); lineTo(15f, 4.5f); lineTo(4.5f, 4.5f); lineTo(4.5f, 15f); lineTo(9f, 15f)
    }

    val Check: ImageVector = icon("Check") {
        moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f)
    }

    val Close: ImageVector = icon("Close") {
        moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f)
    }

    val Back: ImageVector = icon("Back") {
        moveTo(19f, 12f); lineTo(5f, 12f); moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f)
    }

    val Edit: ImageVector = icon("Edit") {
        moveTo(4f, 20f); lineTo(8.5f, 19f); lineTo(20f, 7.5f); lineTo(16.5f, 4f)
        lineTo(5f, 15.5f); close()
        moveTo(14f, 6.5f); lineTo(17.5f, 10f)
    }

    val Trash: ImageVector = icon("Trash") {
        moveTo(4f, 7f); lineTo(20f, 7f)
        moveTo(9f, 7f); lineTo(9f, 4.5f); lineTo(15f, 4.5f); lineTo(15f, 7f)
        moveTo(6.5f, 7f); lineTo(7.5f, 20f); lineTo(16.5f, 20f); lineTo(17.5f, 7f)
        moveTo(10f, 11f); lineTo(10f, 16f); moveTo(14f, 11f); lineTo(14f, 16f)
    }

    val Pause: ImageVector = icon("Pause") {
        moveTo(9f, 6f); lineTo(9f, 18f); moveTo(15f, 6f); lineTo(15f, 18f)
    }

    val Download: ImageVector = icon("Download") {
        moveTo(12f, 4f); lineTo(12f, 15f)
        moveTo(7f, 10.5f); lineTo(12f, 15.5f); lineTo(17f, 10.5f)
        moveTo(5f, 19.5f); lineTo(19f, 19.5f)
    }

    val External: ImageVector = icon("External") {
        moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f)
        moveTo(20f, 4f); lineTo(11f, 13f)
        moveTo(10f, 5f); lineTo(5f, 5f); lineTo(5f, 19f); lineTo(19f, 19f); lineTo(19f, 14f)
    }

    val Lock: ImageVector = icon("Lock") {
        moveTo(6f, 11f); lineTo(18f, 11f); lineTo(18f, 20f); lineTo(6f, 20f); close()
        moveTo(8.5f, 11f); lineTo(8.5f, 8f); arcTo(3.5f, 3.5f, 0f, false, true, 15.5f, 8f)
        lineTo(15.5f, 11f)
    }

    val Refresh: ImageVector = icon("Refresh") {
        moveTo(19f, 12f); arcTo(7f, 7f, 0f, true, true, 7.2f, 7f)
        moveTo(7f, 3.5f); lineTo(7f, 7.5f); lineTo(11f, 7.5f)
    }
}
