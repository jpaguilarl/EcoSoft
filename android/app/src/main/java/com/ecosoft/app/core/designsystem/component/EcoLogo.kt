package com.ecosoft.app.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import com.ecosoft.app.R
import com.ecosoft.app.core.designsystem.theme.EcoShape

@Composable
internal fun EcoLogo(modifier: Modifier = Modifier, description: String? = "EcoSoft") {
    Image(
        painter = painterResource(R.drawable.ecosoft_logo),
        contentDescription = description,
        modifier = modifier.aspectRatio(1f).clip(EcoShape.lg),
    )
}
