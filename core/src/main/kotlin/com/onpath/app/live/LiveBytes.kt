package com.onpath.app.live

import com.onpath.app.wire.Wire

/**
 * The live formats' one helper on top of the shared byte writer [Wire.Out] (D1, 2026-12-15: LiveOut / LiveIn were copies
 * of it): a field holding one number (never negative).
 */
internal fun Wire.Out.number(tag: Int, v: Long) = field(tag, Wire.Out().apply { varint(v.coerceAtLeast(0)) }.toArray())
