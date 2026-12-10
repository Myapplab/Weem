package com.kuryelog.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kuryelog.app.core.Home
import com.kuryelog.app.core.HomeWatch
import com.kuryelog.app.core.Shift
import com.kuryelog.app.core.Store
import com.kuryelog.app.link.LinkHub
import com.kuryelog.logic.core.BootPlan
import com.kuryelog.logic.link.LinkRole

/**
 * S48-3: telefon açılınca ya da uygulama güncellenince (S44 ev izleme + otomatik vardiya) kendiliğinden başlama. Uygulama süreci açılırken
 * [WeemApplication] link ve diğer çalışma zamanlarını zaten kurar; burada ev izleme ve açık kalmış vardiya servisi başlar. Her adım korumalı
 * (Android arka plandan ön plan servisini reddedebilir). Erişilebilirlik servisine dokunulmaz: sistem yeniden bağlar.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val plan = BootPlan.decide(
            intent?.action,
            homeSet = runCatching { Home.point(context) != null }.getOrDefault(false),
            shiftOpen = runCatching { Store.shiftOn(context) }.getOrDefault(false),
            linkRoleSet = runCatching { LinkHub.role.value != LinkRole.OFF }.getOrDefault(false),
        )
        if (!plan.any) return
        Store.guarded(context, "boot") {
            Store.event(context, "boot_plan", org.json.JSONObject().put("home", plan.home).put("shift", plan.shift).put("link", plan.link))
            if (plan.home) HomeWatch.recheck(context)
            // Açık kalmış vardiya: START eylemi, açık vardiyada yalnız sürdürür (ShiftMachine yapışkan dal; yenisini açmaz).
            if (plan.shift) runCatching { Shift.start(context) }
        }
    }
}
