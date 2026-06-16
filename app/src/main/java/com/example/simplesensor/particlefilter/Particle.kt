package com.example.simplesensor.particlefilter

data class Particle(
    var x: Float,
    var y: Float,
    var x_prev: Float = x,
    var y_prev: Float = y,
    var is_alive: Boolean = true,
    var heading: Float = 0f,
    var strideScale: Float = 1f,
    var turnGain: Float = 1f
)
