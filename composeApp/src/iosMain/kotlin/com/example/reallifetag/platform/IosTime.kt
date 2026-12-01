package com.example.reallifetag.platform

import platform.Foundation.*

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
