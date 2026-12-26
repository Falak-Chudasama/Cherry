package com.cherry.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val CherryShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),  // radius-sm: status tags
    small = RoundedCornerShape(10.dp),      // radius-md: 38dp pastel icon/checkbox tiles, inputs
    medium = RoundedCornerShape(20.dp),     // radius-lg: elevated cards, telemetry bar, notes well
    large = RoundedCornerShape(28.dp),      // radius-xl: bottom-sheet tops, modals, drawers
    extraLarge = RoundedCornerShape(50),    // radius-full: floating chips, circular icon buttons, pills
)
