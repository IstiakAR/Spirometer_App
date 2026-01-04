package com.example.spirometer.ble

object SpirometerUuids {
    const val NAME_PREFIX = "Spirometer"

    const val SERVICE_UUID = "0000abcd-0000-1000-8000-00805f9b34fb"
    const val DATA_CHAR_UUID = "0000dcba-0000-1000-8000-00805f9b34fb"
    const val CONTROL_CHAR_UUID = "0000dcc0-0000-1000-8000-00805f9b34fb"

    const val CMD_REFRESH = 'R'
    const val CMD_DELETE = 'D'
}
