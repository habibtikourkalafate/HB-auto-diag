package com.autodiag

import android.content.Context
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// ===== بيانات الأكواد =====
data class Dtc(
    val code: String,
    val titleEn: String, val titleAr: String, val titleFr: String,
    val descEn: String, val descAr: String, val descFr: String,
    val causesEn: List<String>, val causesAr: List<String>, val causesFr: List<String>,
    val symptomsEn: List<String>, val symptomsAr: List<String>, val symptomsFr: List<String>,
    val checkEn: String, val checkAr: String, val checkFr: String,
    val related: List<String>
)

fun jArr(a: JSONArray?): List<String> {
    if (a == null) return emptyList()
    val l = mutableListOf<String>()
    for (i in 0 until a.length()) l.add(a.getString(i))
    return l
}

fun loadCodes(ctx: Context): List<Dtc> {
    val text = ctx.assets.open("codes.json").bufferedReader().use { it.readText() }
    val arr = JSONArray(text)
    val list = mutableListOf<Dtc>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        list.add(
            Dtc(
                code = o.optString("code"),
                titleEn = o.optString("t_en"),
                titleAr = o.optString("t_ar"),
                titleFr = o.optString("t_fr"),
                descEn = o.optString("d_en"),
                descAr = o.optString("d_ar"),
                descFr = o.optString("d_fr"),
                causesEn = jArr(o.optJSONArray("c_en")),
                causesAr = jArr(o.optJSONArray("c_ar")),
                causesFr = jArr(o.optJSONArray("c_fr")),
                symptomsEn = jArr(o.optJSONArray("s_en")),
                symptomsAr = jArr(o.optJSONArray("s_ar")),
                symptomsFr = jArr(o.optJSONArray("s_fr")),
                checkEn = o.optString("chk_en"),
                checkAr = o.optString("chk_ar"),
                checkFr = o.optString("chk_fr"),
                related = jArr(o.optJSONArray("r"))
            )
        )
    }
    return list
}

// ===== التفعيل =====
object Activation {
    private const val SECRET = "AutoDiag-2024-CHANGE-ME-TO-RANDOM-32BYTES!!"

    fun deviceId(ctx: Context): String {
        val aid = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
        val p = ctx.getSharedPreferences("id", Context.MODE_PRIVATE)
        val u = p.getString("u", null) ?: java.util.UUID.randomUUID().toString().also {
            p.edit().putString("u", it).apply()
        }
        val d = MessageDigest.getInstance("SHA-256").digest("$aid|$u".toByteArray())
        return d.joinToString("") { "%02X".format(it) }.take(16)
    }

    fun code(deviceId: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(SECRET.toByteArray(), "HmacSHA256"))
        val h = mac.doFinal(deviceId.uppercase().toByteArray())
        val b = Base64.encodeToString(h, Base64.NO_WRAP or Base64.NO_PADDING)
            .replace("+", "A").replace("/", "B")
        return b.take(12).uppercase()
    }

    fun verify(deviceId: String, input: String) =
        code(deviceId).equals(input.trim().uppercase(), true)
}

// ===== التجربة المجانية 72 ساعة =====
object Trial {
    private const val PREF = "trial"
    private const val K_S = "s"
    private const val K_G = "g"
    private const val MS = 72L * 3600 * 1000
    private const val SIGN = "TRIAL-SIGN-KEY-CHANGE-ME"

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        if (p.contains(K_S)) return
        val now = System.currentTimeMillis()
        p.edit().putLong(K_S, now).putString(K_G, sign(now)).apply()
    }

    fun expired(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val s = p.getLong(K_S, 0)
        val g = p.getString(K_G, "") ?: ""
        if (s == 0L || g != sign(s)) return true
        return System.currentTimeMillis() - s > MS
    }

    private fun sign(v: Long): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(SIGN.toByteArray(), "HmacSHA256"))
        return mac.doFinal(v.toString().toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

// ===== النشاط الرئيسي =====
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Trial.init(this)
        setContent { App() }
    }
}

enum class Scr { SEARCH, DETAIL, SETTINGS, ACTIVATE }

@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var lang by remember { mutableStateOf(prefs.getString("lang", "ar")!!) }
    var activated by remember { mutableStateOf(prefs.getBoolean("act", false)) }
    var screen by remember { mutableStateOf(Scr.SEARCH) }
    var selectedCode by remember { mutableStateOf("") }
    val codes = remember { loadCodes(ctx) }
    val deviceId = remember { Activation.deviceId(ctx) }
    val trialExpired = remember { Trial.expired(ctx) }
    val needsActivation = trialExpired && !activated

    MaterialTheme {
        Surface {
            when {
                needsActivation -> ActivationScreen(deviceId, lang) {
                    prefs.edit().putBoolean("act", true).apply()
                    activated = true
                    screen = Scr.SEARCH
                }
                screen == Scr.SEARCH -> SearchScreen(codes, lang,
                    onOpen = { selectedCode = it; screen = Scr.DETAIL },
                    onSettings = { screen = Scr.SETTINGS })
                screen == Scr.DETAIL -> {
                    val d = codes.find { it.code == selectedCode }
                    DetailScreen(d, lang) { screen = Scr.SEARCH }
                }
                screen == Scr.SETTINGS -> SettingsScreen(lang,
                    onLang = { l -> lang = l; prefs.edit().putString("lang", l).apply() },
                    onBack = { screen = Scr.SEARCH })
            }
        }
    }
}

@Composable
fun SearchScreen(codes: List<Dtc>, lang: String, onOpen: (String) -> Unit, onSettings: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val filtered = remember(q, lang) {
        if (q.isBlank()) codes.take(50)
        else codes.filter {
            it.code.contains(q.uppercase()) || title(it, lang).contains(q, ignoreCase = true)
        }
    }
    Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("AutoDiag", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f))
            TextButton(onClick = onSettings) { Text("⚙") }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = q,
            onValueChange = { q = it },
            label = { Text(labelSearch(lang)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn {
            items(filtered) { d ->
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .clickable { onOpen(d.code) }
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(d.code, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium)
                        Text(title(d, lang), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun DetailScreen(d: Dtc?, lang: String, onBack: () -> Unit) {
    if (d == null) { Text("Not found"); return }
    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← " + labelBack(lang)) }
            Spacer(Modifier.weight(1f))
            Text(d.code, style = MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(8.dp))
        Card(colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Text(disclaimer(lang), Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(12.dp))
        Text(title(d, lang), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))

        if (desc(d, lang).isNotBlank()) {
            Section(label(lang, "desc")) { Text(desc(d, lang)) }
        }
        if (causes(d, lang).isNotEmpty()) {
            Section(label(lang, "causes")) {
                causes(d, lang).forEachIndexed { i, c ->
                    Text("${i + 1}. $c", Modifier.padding(vertical = 4.dp))
                }
            }
        }
        if (symptoms(d, lang).isNotEmpty()) {
            Section(label(lang, "symptoms")) {
                symptoms(d, lang).forEach { Text("• $it", Modifier.padding(vertical = 2.dp)) }
            }
        }
        if (check(d, lang).isNotBlank()) {
            Section(label(lang, "check")) { Text(check(d, lang)) }
        }
        if (d.related.isNotEmpty()) {
            Section(label(lang, "related")) { Text(d.related.joinToString(", ")) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun Section(title: String, body: @Composable () -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        body()
    }
}

@Composable
fun SettingsScreen(lang: String, onLang: (String) -> Unit, onBack: () -> Unit) {
    Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← " + labelBack(lang)) }
            Spacer(Modifier.weight(1f))
            Text(label(lang, "settings"), style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(16.dp))
        listOf("ar" to "العربية", "fr" to "Français", "en" to "English").forEach { (c, l) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            ) {
                RadioButton(selected = lang == c, onClick = { onLang(c) })
                Text(l)
            }
        }
    }
}

@Composable
fun ActivationScreen(deviceId: String, lang: String, onActivated: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    Column(Modifier.padding(24.dp)) {
        Text(label(lang, "trialExpired"), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))
        Text(label(lang, "deviceId"), style = MaterialTheme.typography.titleSmall)
        SelectionContainer {
            Text(deviceId, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.headlineMedium)
        }
        Text(label(lang, "sendId"), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = code,
            onValueChange = { code = it; error = false },
            label = { Text(label(lang, "enterCode")) },
            isError = error,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        if (error) Text(label(lang, "invalid"), color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (Activation.verify(deviceId, code)) onActivated() else error = true
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(label(lang, "activate")) }
    }
}

// ===== الترجمة =====
fun title(d: Dtc, l: String) = when (l) {
    "ar" -> d.titleAr.ifBlank { d.titleEn }
    "fr" -> d.titleFr.ifBlank { d.titleEn }
    else -> d.titleEn
}
fun desc(d: Dtc, l: String) = when (l) {
    "ar" -> d.descAr.ifBlank { d.descEn }
    "fr" -> d.descFr.ifBlank { d.descEn }
    else -> d.descEn
}
fun causes(d: Dtc, l: String) = when (l) {
    "ar" -> d.causesAr.ifEmpty { d.causesEn }
    "fr" -> d.causesFr.ifEmpty { d.causesEn }
    else -> d.causesEn
}
fun symptoms(d: Dtc, l: String) = when (l) {
    "ar" -> d.symptomsAr.ifEmpty { d.symptomsEn }
    "fr" -> d.symptomsFr.ifEmpty { d.symptomsEn }
    else -> d.symptomsEn
}
fun check(d: Dtc, l: String) = when (l) {
    "ar" -> d.checkAr.ifBlank { d.checkEn }
    "fr" -> d.checkFr.ifBlank { d.checkEn }
    else -> d.checkEn
}

fun labelSearch(l: String) = when (l) {
    "ar" -> "ابحث بالكود أو العطل"
    "fr" -> "Rechercher un code"
    else -> "Search code or fault"
}
fun labelBack(l: String) = when (l) {
    "ar" -> "رجوع"; "fr" -> "Retour"; else -> "Back"
}
fun disclaimer(l: String) = when (l) {
    "ar" -> "⚠️ ظهور الكود لا يعني تلف القطعة — افحص الأسباب قبل الاستبدال."
    "fr" -> "⚠️ Un code ne signifie pas que la pièce est défectueuse."
    else -> "⚠️ A code does not mean the part is faulty — check causes first."
}
fun label(l: String, k: String): String {
    val en = mapOf(
        "desc" to "Description", "causes" to "Possible causes",
        "symptoms" to "Symptoms", "check" to "Check method",
        "related" to "Related codes", "settings" to "Settings",
        "trialExpired" to "Trial expired — activation required",
        "deviceId" to "Device ID", "sendId" to "Send this ID to the owner to receive an activation code",
        "enterCode" to "Enter activation code", "activate" to "Activate",
        "invalid" to "Invalid code"
    )
    val ar = mapOf(
        "desc" to "الوصف", "causes" to "الأسباب المحتملة",
        "symptoms" to "الأعراض", "check" to "طريقة الفحص",
        "related" to "أكواد مرتبطة", "settings" to "الإعدادات",
        "trialExpired" to "انتهت التجربة — التفعيل مطلوب",
        "deviceId" to "معرّف الجهاز",
        "sendId" to "أرسل هذا المعرّف للمالك لتحصل على كود التفعيل",
        "enterCode" to "أدخل كود التفعيل", "activate" to "تفعيل",
        "invalid" to "كود غير صحيح"
    )
    val fr = mapOf(
        "desc" to "Description", "causes" to "Causes possibles",
        "symptoms" to "Symptômes", "check" to "Méthode de vérification",
        "related" to "Codes liés", "settings" to "Paramètres",
        "trialExpired" to "Essai expiré — activation requise",
        "deviceId" to "ID de l'appareil",
        "sendId" to "Envoyez cet ID au propriétaire pour recevoir un code",
        "enterCode" to "Entrez le code d'activation",
        "activate" to "Activer", "invalid" to "Code invalide"
    )
    return when (l) {
        "ar" -> ar[k] ?: en[k] ?: k
        "fr" -> fr[k] ?: en[k] ?: k
        else -> en[k] ?: k
    }
}
