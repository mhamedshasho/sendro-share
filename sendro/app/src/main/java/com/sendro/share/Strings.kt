package com.sendro.share

/** Runtime language for service notifications and history labels. */
internal object Strings {
    @Volatile var english: Boolean = false
    @Volatile var receivedLabel: String = "استقبال"

    private val arabic = mapOf(
        "Ready to receive" to "جاهز لاستقبال الملفات",
        "Receiving" to "استقبال",
        "Receiving is off" to "الاستقبال متوقف",
        "Receiving status" to "حالة الاستقبال",
        "SENDRO receiving status" to "حالة خدمة استقبال الملفات في SENDRO",
        "Connection and file requests" to "طلبات الاتصال والملفات",
        "Each incoming device and file needs your approval" to "يحتاج كل جهاز وملف وارد إلى موافقتك",
        "Turn off" to "إيقاف",
        "Visible to nearby devices" to "ظاهر للأجهزة القريبة",
        "Connected with" to "متصل مع",
        "Connection request" to "طلب اتصال",
        "Incoming file" to "ملف وارد",
        "wants to send you files" to "يريد إرسال ملفات إليك",
        "from" to "من",
        "Accept" to "قبول",
        "Decline" to "رفض",
        "Accept to allow this device to connect." to "اقبل للسماح لهذا الجهاز بالاتصال.",
        "The file is saved only after you accept." to "لن يُحفظ الملف إلا بعد موافقتك.",
        "Connection declined" to "تم رفض الاتصال",
        "Received" to "تم استقبال",
        "File declined" to "تم رفض الملف",
        "Unknown SENDRO message" to "رسالة SENDRO غير معروفة",
        "Invalid transfer batch" to "دفعة النقل غير صالحة",
        "Not enough free storage for" to "لا توجد مساحة كافية للملف",
        "Connection ended" to "انتهى الاتصال",
        "QR device" to "جهاز QR",
        "Bluetooth device" to "جهاز Bluetooth",
        "Scan the QR code shown on the receiver" to "امسح رمز QR الظاهر على جهاز الاستقبال",
        "Invalid pairing data" to "بيانات الاقتران غير صالحة",
        "Wi-Fi Direct is not ready yet. Same Wi-Fi network still works." to "Wi-Fi Direct غير جاهز بعد؛ الشبكة نفسها تعمل كبديل.",
        "Could not start receiving" to "تعذر تشغيل الاستقبال",
        "Could not start Bluetooth receiving" to "تعذر تشغيل استقبال Bluetooth",
        "Receiving over Bluetooth" to "الاستقبال عبر Bluetooth",
        "device(s)" to "جهاز"
    )

    fun tr(key: String): String = if (english) key else arabic[key] ?: key
}
