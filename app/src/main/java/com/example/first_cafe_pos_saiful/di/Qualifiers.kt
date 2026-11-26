package com.example.first_cafe_pos_saiful.di

import javax.inject.Qualifier

/** A scope that lives as long as the process; work launched here is NOT cancelled by rotation or leaving a screen. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope
