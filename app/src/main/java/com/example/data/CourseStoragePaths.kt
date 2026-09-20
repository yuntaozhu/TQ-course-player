package com.example.data

/**
 * Canonical USB / local course roots for the Tanqi robot player.
 * Production U-Disk: /mnt/usb_storage/USB_DISK2/udisk0
 */
object CourseStoragePaths {
    const val USB_PRIMARY = "/mnt/usb_storage/USB_DISK2/udisk0"
    const val USB_FALLBACK = "/mnt/usb_storage"

    val scanRoots: List<String> = listOf(
        USB_PRIMARY,
        "/mnt/usb_storage/USB_DISK2",
        USB_FALLBACK,
        "/storage/udisk0",
        "/storage/usb_storage",
        "/storage/usbotg",
        "/mnt/usbotg",
        "/mnt/udisk"
    )

    /** Dev machine mirror when debugging on PC-synced storage */
    const val DEV_COURSE_ROOT = "G:/课件"
}
