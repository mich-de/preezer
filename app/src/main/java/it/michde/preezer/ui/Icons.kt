package it.michde.preezer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Le poche icone Material che servono, senza dipendere da material-icons. */
object Icons {
    val Play = icon("M8,5v14l11,-7z")
    val Pause = icon("M6,19h4V5H6v14zM14,5v14h4V5h-4z")
    val PauseRounded = icon(
        "M8,19c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2s-2,0.9 -2,2v10c0,1.1 0.9,2 2,2z" +
            "M16,5c-1.1,0 -2,0.9 -2,2v10c0,1.1 0.9,2 2,2s2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2z",
    )
    val PlayRounded = icon(
        "M8,6.82v10.36c0,0.79 0.87,1.27 1.54,0.84l8.14,-5.18c0.62,-0.39 0.62,-1.29 0,-1.69L9.54,5.98C8.87,5.55 8,6.03 8,6.82z",
    )
    val Next = icon("M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z")
    val Previous = icon("M6,6h2v12H6zM9.5,12l8.5,6V6z")
    val Home = icon("M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z")
    val Back = icon("M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z")
    val OpenExternal = icon(
        "M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2v7z" +
            "M14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z",
    )
    val Search = icon(
        "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 " +
            "5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5z" +
            "M9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
    )
    val Settings = icon(
        "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.64l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.64l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.5 -0.12,-0.64L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z",
    )
    val Copy = icon(
        "M16,1H4c-1.1,0 -2,0.9 -2,2v14h2V3h12V1zm3,4H8c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h11c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2zm0,16H8V7h11v14z",
    )
    val Download = icon("M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z")
    val Check = icon("M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z")
    val Heart = icon(
        "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09 " +
            "C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z",
    )
    val Explore = icon(
        "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2z" +
            "M11,16.5L7.5,13l1.42,-1.42L11,13.67l4.08,-4.09L16.5,11l-5.5,5.5z",
    )
    val ChevronDown = icon("M7.41,8.59L12,13.17l4.59,-4.58L18,10l-6,6 -6,-6z")
    val Shuffle = icon("M10.59,9.17L5.41,4 4,5.41l5.17,5.17 1.42,-1.41zM14.5,4l2.04,2.04L4,18.59 5.41,20 17.96,7.96 20,10V4h-5.5zm0.33,9.41l-1.41,1.41 3.13,3.13L14.5,20H20v-5.5l-2.04,2.04-3.13,-3.13z")
    val Repeat = icon("M7,7h10v3l4,-4 -4,-4v3H5v6h2v-3zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2v3z")
    val Close = icon("M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z")
    val Update = icon("M17,1.01L7,1c-1.1,0 -2,0.9 -2,2v18c0,1.1 0.9,2 2,2h10c1.1,0 2,-0.9 2,-2V3c0,-1.1 -0.9,-1.99 -2,-1.99zM17,19H7V5h10v14zM16,13h-3V8h-2v5H8l4,4 4,-4z")
    val QueueAdd = icon("M14,10H2v2h12v-2zm0,-4H2v2h12V6zm4,8v-4h-2v4h-4v2h4v4h2v-4h4v-2h-4zM2,16h8v-2H2v2z")

    // Icone a tratto sottile arrotondato per il player vinile.
    val ChevronDownThin = strokeIcon("M6,9l6,6 6,-6", 2.0f)
    val HeartOutline = strokeIcon(
        "M12,20.5l-1.35,-1.23C5.6,14.68 2.5,11.86 2.5,8.4 2.5,5.58 4.72,3.4 7.5,3.4c1.6,0 3.14,0.75 4.5,2.08" +
            "C13.36,4.15 14.9,3.4 16.5,3.4 19.28,3.4 21.5,5.58 21.5,8.4c0,3.46 -3.1,6.28 -8.15,10.87L12,20.5z",
        1.85f,
    )
    val DownloadThin = strokeIcon(
        "M12,4v10M8,10.5l4,4 4,-4M5,16.5v1.5c0,1.1 0.9,2 2,2h10c1.1,0 2,-0.9 2,-2v-1.5",
        1.85f,
    )
    val OpenExternalThin = strokeIcon(
        "M14,4h6v6M20,4l-8.5,8.5M18,13.5v4.5c0,1.1 -0.9,2 -2,2H6c-1.1,0 -2,-0.9 -2,-2V8c0,-1.1 0.9,-2 2,-2h4.5",
        1.85f,
    )
    val RepeatThin = strokeIcon(
        "M17,4l3,3 -3,3M4,11V9c0,-1.1 0.9,-2 2,-2h14M7,20l-3,-3 3,-3M20,13v2c0,1.1 -0.9,2 -2,2H4",
        1.8f,
    )
    val ShuffleThin = strokeIcon(
        "M16,4h4v4M4,20L20,4M20,16v4h-4M14.5,14.5L20,20M4,4l5.5,5.5",
        1.8f,
    )
    val LyricsThin = strokeIcon(
        "M12,3a3,3 0 0,0 -3,3v5a3,3 0 0,0 6,0V6a3,3 0 0,0 -3,-3z" +
            "M19,10v1a7,7 0 0,1 -14,0v-1M12,18v3M8,21h8",
        1.85f,
    )
    val FullscreenThin = strokeIcon(
        "M4,9V4h5M20,9V4h-5M4,15v5h5M20,15v5h-5",
        1.85f,
    )
    val FullscreenExitThin = strokeIcon(
        "M9,4v5H4M15,4v5h5M9,20v-5H4M15,20v-5h5",
        1.85f,
    )

    private fun icon(path: String) = ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black)).build()

    private fun strokeIcon(path: String, width: Float = 1.85f) = ImageVector.Builder(
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes(path),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()
}
