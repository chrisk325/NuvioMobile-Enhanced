package com.nuvio.app.features.search

import coil3.transform.Transformation

/** Crops a poster to the size it is requested at and rounds its corners by [radius] pixels. */
internal expect fun posterWallRounding(radius: Float): Transformation
