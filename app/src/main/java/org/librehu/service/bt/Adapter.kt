package org.librehu.service.bt

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context

/** The head unit's Bluetooth, on or off; null when it has none. */
internal val Context.bluetoothAdapter: BluetoothAdapter?
    get() = getSystemService(BluetoothManager::class.java)?.adapter
