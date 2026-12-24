package com.nuvio.app.features.search

import coil3.transform.RoundedCornersTransformation
import coil3.transform.Transformation

internal actual fun posterWallRounding(radius: Float): Transformation = RoundedCornersTransformation(radius)
