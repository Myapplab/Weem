package com.kuryelog.logic.core

/**
 * S48-3: telefon açılınca ya da uygulama güncellenince hangi servisler başlasın (saf karar; `BootReceiver` uygular). Yalnız iki sistem
 * olayı tanınır; başka eylem, boş ya da sahte intent hiçbir şey başlatmaz. Erişilebilirlik servisini sistem kendisi yeniden bağlar.
 */
object BootPlan {
    const val ACTION_BOOT = "android.intent.action.BOOT_COMPLETED"
    const val ACTION_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"

    /** [home]: ev izleme (`HomeWatch.recheck`), [shift]: açık kalmış vardiyanın servisi, [link]: 2 telefon servisi (rol kayıtlıysa uygulama açılışında kurulur). */
    data class Plan(val home: Boolean, val shift: Boolean, val link: Boolean) {
        val any get() = home || shift || link
    }

    val NONE = Plan(home = false, shift = false, link = false)

    fun decide(action: String?, homeSet: Boolean, shiftOpen: Boolean, linkRoleSet: Boolean): Plan =
        if (action != ACTION_BOOT && action != ACTION_REPLACED) NONE else Plan(homeSet, shiftOpen, linkRoleSet)
}
