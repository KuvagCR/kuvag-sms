package cz.kuvag.sms

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

class MainActivity : Activity() {

    private lateinit var result: TextView
    private lateinit var phoneInput: EditText
    private lateinit var batchInfo: TextView
    private lateinit var sendBatchButton: Button
    private lateinit var cancelBatchButton: Button

    private val phonePermissionRequestCode = 41
    private val smsPermissionRequestCode = 42
    private val importRequestCode = 43

    private val testMessage =
        "Testovaci SMS KUVAG – overeni sluzebni SIM."

    private val handler = Handler(Looper.getMainLooper())

    private var importedBatch: SmsBatch? = null
    private var sendingInProgress = false
    private var cancelRequested = false

    data class SmsRecipient(
        val name: String,
        val phone: String,
        val personalNumber: String
    )

    data class SmsBatch(
        val message: String,
        val recipients: List<SmsRecipient>
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 40, 32, 32)
            gravity = Gravity.TOP
        }

        val heading = TextView(this).apply {
            text = "KUVAG SMS"
            textSize = 23f
        }

        result = TextView(this).apply {
            textSize = 17f
            text =
                "Aplikace ověří služební SIM ve slotu 2. " +
                "Bez ručního potvrzení se žádná rozesílka nespustí."
            setPadding(0, 24, 0, 24)
        }

        val checkButton = Button(this).apply {
            text = "Zkontrolovat SIM"
            setOnClickListener {
                checkPermissionAndRead()
            }
        }

        phoneInput = EditText(this).apply {
            hint = "Tvoje vlastní telefonní číslo"
            inputType = InputType.TYPE_CLASS_PHONE
            textSize = 17f
        }

        val messageLabel = TextView(this).apply {
            text = "Zkušební zpráva: $testMessage"
            textSize = 16f
            setPadding(0, 20, 0, 20)
        }

        val testButton = Button(this).apply {
            text = "Připravit testovací SMS"
            setOnClickListener {
                prepareTestSms()
            }
        }

        val separator = TextView(this).apply {
            text = "Hromadná rozesílka"
            textSize = 21f
            setPadding(0, 40, 0, 12)
        }

        val importDescription = TextView(this).apply {
            text =
                "Načti balíček KUVAG_SMS.json vytvořený webovou aplikací. " +
                "Před odesláním se zobrazí počet příjemců, text zprávy " +
                "a použitá služební SIM."
            textSize = 15f
            setPadding(0, 0, 0, 16)
        }

        val importButton = Button(this).apply {
            text = "Načíst připravenou rozesílku"
            setOnClickListener {
                openBatchFile()
            }
        }

        batchInfo = TextView(this).apply {
            text = "Žádná rozesílka zatím nebyla načtena."
            textSize = 16f
     
