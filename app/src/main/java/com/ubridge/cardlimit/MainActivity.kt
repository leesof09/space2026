package com.ubridge.cardlimit

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var tvPermissionStatus: TextView
    private lateinit var tvNotificationAccessStatus: TextView
    private lateinit var tvPreviewRemaining: TextView
    private lateinit var tvPreviewSub: TextView
    private lateinit var etCardName: EditText
    private lateinit var etKeywords: EditText
    private lateinit var etAllowedSenders: EditText
    private lateinit var etMonthlyLimit: EditText
    private lateinit var etUsedAmount: EditText
    private lateinit var etResetDay: EditText
    private lateinit var etAlertPercent: EditText
    private lateinit var etTestSms: EditText
    private lateinit var tvLogs: TextView
    private lateinit var tvAppVersion: TextView

    private val smsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        updatePermissionStatus()
        Toast.makeText(
            this,
            if (granted) "문자 수신 권한이 허용됐어요." else "권한이 거부되어 자동 업데이트가 안 됩니다.",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvPermissionStatus = findViewById(R.id.tvPermissionStatus)
        tvNotificationAccessStatus = findViewById(R.id.tvNotificationAccessStatus)
        tvPreviewRemaining = findViewById(R.id.tvPreviewRemaining)
        tvPreviewSub = findViewById(R.id.tvPreviewSub)
        etCardName = findViewById(R.id.etCardName)
        etKeywords = findViewById(R.id.etKeywords)
        etAllowedSenders = findViewById(R.id.etAllowedSenders)
        etMonthlyLimit = findViewById(R.id.etMonthlyLimit)
        etUsedAmount = findViewById(R.id.etUsedAmount)
        etResetDay = findViewById(R.id.etResetDay)
        etAlertPercent = findViewById(R.id.etAlertPercent)
        etTestSms = findViewById(R.id.etTestSms)
        tvLogs = findViewById(R.id.tvLogs)
        tvAppVersion = findViewById(R.id.tvAppVersion)
        tvAppVersion.text = appVersionLabel()

        findViewById<Button>(R.id.btnRequestPermission).setOnClickListener {
            smsPermissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
        }

        findViewById<Button>(R.id.btnRequestNotificationAccess).setOnClickListener {
            openNotificationAccessSettings()
        }

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            saveAndRefresh()
        }

        findViewById<Button>(R.id.btnReset).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("사용누계 초기화")
                .setMessage("이번 달 사용누계를 0원으로 초기화할까요?")
                .setNegativeButton("취소", null)
                .setPositiveButton("초기화") { _, _ ->
                    CardLimitStore.resetUsed(this)
                    CardLimitWidgetProvider.updateAllWidgets(this)
                    render()
                    Toast.makeText(this, "0원으로 초기화했어요.", Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        findViewById<Button>(R.id.btnTestSms).setOnClickListener {
            val sample = etTestSms.text.toString()
            val parsed = CardSmsParser.parse(sample, etKeywords.text.toString())
            if (parsed == null) {
                Toast.makeText(
                    this,
                    "이 문자는 설정한 키워드(대상 카드)와 맞지 않거나 카드 문자 형식·금액(원)을 인식하지 못했어요.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            val newUsed = CardLimitStore.applyParsedSms(this, parsed)
            if (newUsed == null) {
                Toast.makeText(this, "15초 안에 같은 금액의 거래가 이미 반영돼 건너뛰었어요.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            CardLimitWidgetProvider.updateAllWidgets(this)
            etTestSms.setText("")
            render()
            Toast.makeText(this, "테스트 문자를 반영했어요!", Toast.LENGTH_SHORT).show()
        }

        updatePermissionStatus()
        render()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
        render()
        CardLimitWidgetProvider.updateAllWidgets(this)
    }

    private fun updatePermissionStatus() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECEIVE_SMS
        ) == PackageManager.PERMISSION_GRANTED
        tvPermissionStatus.text = if (granted) {
            "SMS 수신 권한: 허용됨 (실시간 반영 중)"
        } else {
            "SMS 수신 권한: 필요함 (아래 버튼으로 허용해 주세요)"
        }

        tvNotificationAccessStatus.text = if (isNotificationAccessGranted()) {
            "알림 접근 권한: 허용됨 (문자·RCS 알림 자동 반영)"
        } else {
            "알림 접근 권한: 꺼짐 (RCS·채팅+ 알림 받으려면 허용해 주세요)"
        }
    }

    /** True when this app's [CardNotificationListenerService] is enabled in Notification access. */
    private fun isNotificationAccessGranted(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabled.split(':').any { entry ->
            entry.substringBefore('/') == packageName
        }
    }

    private fun openNotificationAccessSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: Exception) {
            Toast.makeText(this, "알림 접근 설정 화면을 열지 못했어요. 설정 → 알림 접근에서 허용해 주세요.", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveAndRefresh() {
        val cardName = etCardName.text.toString().trim()
        val keywords = etKeywords.text.toString().trim()
        val allowedSenders = etAllowedSenders.text.toString().trim()
        val limit = parseLong(etMonthlyLimit.text.toString())
        val used = parseLong(etUsedAmount.text.toString())
        val resetDay = etResetDay.text.toString().trim().toIntOrNull()?.coerceIn(1, 31) ?: 1
        val alertPct = etAlertPercent.text.toString().toIntOrNull() ?: 80

        CardLimitStore.saveSettings(this, cardName, keywords, limit, used, alertPct, resetDay, allowedSenders)
        CardLimitWidgetProvider.updateAllWidgets(this)
        render()
        Toast.makeText(this, "저장하고 위젯을 갱신했어요.", Toast.LENGTH_SHORT).show()
    }

    private fun render() {
        val cfg = CardLimitStore.load(this)
        val manWon = cfg.remainingManWon
        tvPreviewRemaining.text = manWon.toString()
        tvPreviewRemaining.setTextColor(
            Color.parseColor(if (manWon < 0L) "#FF6B63" else "#FFFFFF")
        )
        tvPreviewSub.text = String.format(
            Locale.KOREA,
            "남음 %,d원 · 사용 %,d / %,d (%d%%)\n매월 %d일 초기화 · %s",
            cfg.remaining,
            cfg.usedAmount,
            cfg.monthlyLimit,
            cfg.usagePercent,
            cfg.resetDay,
            cfg.lastUpdated
        )

        etCardName.setText(cfg.cardName)
        etKeywords.setText(cfg.keywords)
        etAllowedSenders.setText(cfg.allowedSenders)
        etMonthlyLimit.setText(cfg.monthlyLimit.toString())
        etUsedAmount.setText(cfg.usedAmount.toString())
        etResetDay.setText(cfg.resetDay.toString())
        etAlertPercent.setText(cfg.alertPercent.toString())

        val logs = CardLimitStore.getLogs(this)
        tvLogs.text = if (logs.isEmpty()) {
            "아직 수신된 카드 문자가 없어요."
        } else {
            logs.joinToString("\n\n")
        }
    }

    private fun parseLong(raw: String): Long =
        raw.replace(",", "").trim().toLongOrNull() ?: 0L

    /** Shows the installed app version at the bottom-right of the main screen, e.g. "v1.4.2". */
    @Suppress("DEPRECATION")
    private fun appVersionLabel(): String {
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            null
        }
        return if (versionName.isNullOrBlank()) "v$FALLBACK_VERSION_NAME" else "v$versionName"
    }

    companion object {
        /** Used only when the package versionName cannot be read. Keep in sync with app/build.gradle.kts. */
        private const val FALLBACK_VERSION_NAME = "1.4.2"
    }
}
