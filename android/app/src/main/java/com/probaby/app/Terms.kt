package com.probaby.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/* Terms and privacy. Read once, before anything on the first page works; asked again only when VERSION goes up (a change that matters). */
object Terms {
    const val VERSION = 2; const val DATE = "29.12.2026"; const val MAIL = "alemmaxx1989@gmail.com"
    fun ok(c: Context) = Prefs(c).terms >= VERSION
    class Item(val ms: String, val en: String, val msText: String, val enText: String)
    val use = listOf(
        Item("Alat bantuan sahaja", "A helper only",
            "ProBaby bukan alat perubatan atau alat keselamatan. App ini tidak mengesan masalah nafas, sakit, tercekik atau lemas.",
            "ProBaby is not a medical or safety device. It does not detect breathing problems, illness, choking or suffocation."),
        Item("Jenguk bayi anda", "Check on your baby",
            "App ini tidak menggantikan orang dewasa. Jangan tinggalkan bayi atau anak tanpa penjaga. Kecemasan: telefon 999.",
            "This app does not replace an adult. Never leave a baby or child without a carer. Emergency: call 999."),
        Item("Alarm boleh gagal", "The alarm can fail",
            "Alarm boleh terlepas tangisan atau berbunyi tanpa sebab. App boleh terhenti kerana bateri, internet, haba, tetapan telefon atau app lain. Cuba dulu setiap kali sebelum guna.",
            "The alarm can miss crying or ring for no reason. The app can stop because of battery, internet, heat, phone settings or other apps. Test it each time before use."),
        Item("Letak telefon dengan selamat", "Place the phone safely",
            "Jauhkan telefon, pengecas dan wayar sekurang-kurangnya 1 meter dari bayi. Jangan letak dalam katil bayi. Jangan tutup telefon dengan kain.",
            "Keep the phone, charger and cable at least 1 metre from the baby. Never put them in the cot. Do not cover the phone."),
        Item("Minta izin orang lain", "Ask others first",
            "Guna untuk anak atau jagaan anda sahaja. Beritahu orang lain di rumah, termasuk pengasuh, bahawa ada kamera dan mikrofon. Dilarang guna untuk mengintip atau merakam secara rahsia.",
            "Use it only for a child in your care. Tell others in the home, carers included, that there is a camera and microphone. Spying or secret recording is not allowed."),
        Item("Jaga QR dan Kod Pro", "Keep your QR and Pro code safe",
            "Sesiapa yang ada QR anda boleh melihat dan mendengar kamera anda. Jangan kongsi dengan orang yang anda tidak percaya.",
            "Anyone with your QR can see and hear your camera. Do not share it with people you do not trust."),
        Item("Umur", "Age",
            "Pengguna mesti berumur 18 tahun ke atas.",
            "You must be 18 or older to use this app."),
        Item("Bayaran", "Payment",
            "Pro dibayar sekali, tiada bayaran bulanan. Harga dan had telefon ditunjukkan sebelum bayar. Kalau Pro tidak berfungsi, hubungi kami untuk dibaiki atau bayaran balik mengikut undang-undang.",
            "Pro is paid once, with no monthly fee. The price and phone limit are shown before you pay. If Pro does not work, contact us for a fix or a refund as the law provides."),
        Item("Internet anda", "Your internet",
            "Guna di luar rumah memakai data anda. Caj telco ditanggung oleh anda.",
            "Use away from home takes up your data. Your telco's charges are yours to pay."),
        Item("Lagu dan rakaman", "Songs and recordings",
            "Tambah lagu yang anda berhak guna sahaja. Anda bertanggungjawab atas rakaman yang anda simpan atau kongsi.",
            "Add only songs you have the right to use. You are responsible for the recordings you keep or share."),
        Item("Tanggungjawab kami", "Our responsibility",
            "App diberi seadanya. Setakat yang dibenarkan undang-undang, kami tidak bertanggungjawab atas kerugian kerana app digunakan bertentangan dengan terma ini, atau kerana telefon, bateri, internet atau perkhidmatan pihak lain. Hak anda sebagai pengguna di bawah undang-undang Malaysia kekal.",
            "The app is provided as it is. As far as the law allows, we are not liable for loss caused by use against these terms, or by phones, batteries, internet or other companies' services. Your rights as a consumer under Malaysian law remain."),
        Item("Perubahan dan undang-undang", "Changes and law",
            "App boleh berubah. Perkhidmatan hanya dihentikan selepas notis yang munasabah. Kalau terma penting berubah, kami minta persetujuan semula. Undang-undang Malaysia terpakai.",
            "The app may change. The service ends only after reasonable notice. If important terms change, we ask you again. Malaysian law applies."))
    val privacy = listOf(
        Item("Video, suara dan rakaman", "Video, sound and recordings",
            "Dihantar terus antara telefon anda dan dikunci. Rakaman disimpan dalam telefon anda sahaja. Kami tidak menyimpan dan tidak boleh melihatnya.",
            "Sent directly between your own phones, locked. Recordings stay on your phones only. We do not store them and cannot see them."),
        Item("Data yang kami simpan", "Data we keep",
            "Kalau beli Pro: email, Kod Pro, nombor rujukan bayaran, ID rawak telefon, dan tarikh anda setuju dengan terma ini. Untuk guna di luar rumah: nota sambungan yang dikunci. Untuk elak penyalahgunaan: kiraan guna dengan alamat internet yang disamarkan.",
            "If you buy Pro: email, Pro code, payment reference, a random phone ID, and the date you agreed to these terms. For use away from home: a locked connection note. To stop misuse: a usage count with a masked internet address."),
        Item("Kenapa dan siapa", "Why and who",
            "Data diguna untuk bayaran, sambungan, bantuan dan keselamatan app sahaja. Dikongsi hanya dengan penyedia bayaran, penyedia server dan sambungan, atau bila undang-undang perlukan. Kami tidak menjual data. Server mungkin di luar Malaysia.",
            "Data is used only for payment, connection, support and app security. It is shared only with the payment provider, server and connection providers, or when the law requires. We do not sell data. Servers may be outside Malaysia."),
        Item("Kebenaran telefon", "Phone permissions",
            "Kamera dan mikrofon diguna untuk memantau bayi dan bercakap. Kalau tidak diberi, bahagian itu tidak berfungsi.",
            "The camera and microphone are used to watch the baby and to talk. Without them, those parts do not work."),
        Item("Hak anda", "Your rights",
            "Anda boleh minta untuk melihat, membetulkan atau memadam data anda, atau menarik balik izin. Email diperlukan hanya untuk membeli Pro.",
            "You can ask to see, correct or delete your data, or withdraw consent. An email is needed only to buy Pro."),
        Item("Hubungi kami", "Contact us",
            "Support Team ProBaby\n$MAIL",
            "ProBaby Support Team\n$MAIL"))
}

/* On the first page: do it now, or after the terms are agreed */
fun Activity.agreed(then: Class<*>, go: () -> Unit) { if (Terms.ok(this)) go() else startActivity(Intent(this, TermsActivity::class.java).putExtra("then", then.name)) }

class TermsActivity : AppCompatActivity() {
    private var read = false; private var ticked = false
    override fun onCreate(b: Bundle?) { super.onCreate(b); Lang.en = Prefs(this).en; read = Terms.ok(this); draw() }
    private fun draw() {
        val p = Prefs(this); val done = Terms.ok(this); val r = col().apply { setPadding(dp(20), dp(16), dp(20), dp(16)); background = Sky(context, false) }
        window.statusBarColor = Sky.TOP
        val lang = txt(if (p.en) "BM  |  [EN]" else "[BM]  |  EN", 14, C.CREAM, true).apply { setPadding(dp(14), dp(12), dp(6), dp(12)); setOnClickListener { p.en = !p.en; draw() } }
        r.addView(row().apply { addView(backArrow { finish() }); addView(txt(t("Terma & Privasi", "Terms & Privacy"), 20, C.CREAM, true), lp(0, WRAP, 1f)); addView(lang) }, lp(FILL, WRAP))
        val list = col().apply { setPadding(dp(16), dp(4), dp(16), dp(16)) }
        fun part(title: String, items: List<Terms.Item>, from: Int) { list.addView(txt(title, 18, C.LAMP, true), lp(FILL, WRAP, t = dp(14)))
            items.forEachIndexed { i, x -> list.addView(txt("${from + i}. " + t(x.ms, x.en), 15, C.CREAM, true), lp(FILL, WRAP, t = dp(12))); list.addView(txt(t(x.msText, x.enText), 14, C.SOFT).apply { if (Terms.MAIL in text) { setLinkTextColor(C.LAMP); android.text.util.Linkify.addLinks(this, android.text.util.Linkify.EMAIL_ADDRESSES) } }, lp(FILL, WRAP, t = dp(2))) } }
        part(t("Terma guna", "Terms of use"), Terms.use, 1); part(t("Privasi", "Privacy"), Terms.privacy, Terms.use.size + 1)
        list.addView(txt(t("Tarikh: ", "Date: ") + Terms.DATE, 12, C.SOFT), lp(FILL, WRAP, t = dp(14)))
        val sv = ScrollView(this).apply { background = box(C.CARD, 18); clipToOutline = true; contentDescription = "terms"; addView(list) }
        r.addView(sv, lp(FILL, 0, 1f, t = dp(10)))
        // when this phone agreed, and to which text
        if (done && p.termsAt > 0) r.addView(txt("✓ " + t("Anda setuju pada ", "You agreed on ") + java.text.SimpleDateFormat("dd.MM.yyyy, HH:mm", java.util.Locale.US).format(java.util.Date(p.termsAt)), 15, C.MINT, true).apply { gravity = android.view.Gravity.CENTER; setPadding(0, dp(14), 0, dp(6)) }, lp(FILL, WRAP))
        if (!done) {
            lateinit var next: TextView
            val tick = CheckBox(this).apply { textSize = 15f; setTextColor(C.CREAM); buttonTintList = android.content.res.ColorStateList.valueOf(C.LAMP); minHeight = dp(52); isChecked = ticked }
            next = big(t("Teruskan", "Continue"), C.LAMP, C.NIGHT) { if (Terms.ok(this) || !ticked) return@big
                p.terms = Terms.VERSION; p.termsAt = System.currentTimeMillis(); Pro.again(this)
                val to = when (intent.getStringExtra("then")) { BabyActivity::class.java.name -> SetupActivity.baby(this); ParentActivity::class.java.name -> ParentActivity::class.java; ProActivity::class.java.name -> ProActivity::class.java; else -> null }
                if (to != null) startActivity(Intent(this, to)); finish() }
            fun show() { tick.isEnabled = read; tick.alpha = if (read) 1f else .5f; tick.text = if (read) t("Saya dah baca dan setuju", "I have read and agree") else t("Baca sampai habis dulu", "Read to the end first"); next.isEnabled = ticked; next.alpha = if (ticked) 1f else .4f }
            tick.setOnCheckedChangeListener { _, v -> ticked = v; show() }
            fun end() { if (!read && list.height > 0 && sv.scrollY + sv.height >= list.height - dp(24)) { read = true; show() } }
            sv.setOnScrollChangeListener { _: View, _: Int, _: Int, _: Int, _: Int -> end() }; sv.post { end() }
            r.addView(tick, lp(FILL, WRAP, t = dp(8))); r.addView(next, lp(FILL, WRAP, t = dp(4))); show()
        }
        setContentView(r)
    }
}
