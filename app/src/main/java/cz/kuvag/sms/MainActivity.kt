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
    private lateinit var stopBatchButton: Button

    private val phonePermissionRequestCode = 41
    private val smsPermissionRequestCode = 42
    private val importRequestCode = 43

    private val testMessage =
        "Testovaci SMS KUVAG - overeni sluzebni SIM."

    private val handler = Handler(Looper.getMainLooper())

    private var importedBatch: SmsBatch? = null
    private var sendingInProgress = false
    private var stopRequested = false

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
                "Bez ručního potvrzení se žádná SMS neodešle."
            setPadding(0, 24, 0, 24)
        }

        val checkButton = Button(this).apply {
            text = "Zkontrolovat SIM"
            setOnClickListener {
                checkPermissionAndRead()
            }
        }

        val testHeading = TextView(this).apply {
            text = "Test jedné SMS"
            textSize = 20f
            setPadding(0, 32, 0, 8)
        }

        phoneInput = EditText(this).apply {
            hint = "Tvoje vlastní telefonní číslo"
            inputType = InputType.TYPE_CLASS_PHONE
            textSize = 17f
        }

        val messageLabel = TextView(this).apply {
            text = "Zkušební zpráva: $testMessage"
            textSize = 16f
            setPadding(0, 16, 0, 16)
        }

        val testButton = Button(this).apply {
            text = "Připravit testovací SMS"
            setOnClickListener {
                prepareTestSms()
            }
        }

        val batchHeading = TextView(this).apply {
            text = "Hromadná rozesílka"
            textSize = 20f
            setPadding(0, 40, 0, 8)
        }

        val batchDescription = TextView(this).apply {
            text =
                "Načti soubor KUVAG_SMS.json vytvořený webovou aplikací. " +
                "Před odesláním se zobrazí počet příjemců, text zprávy " +
                "a služební SIM."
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
            setPadding(0, 20, 0, 20)
        }

        sendBatchButton = Button(this).apply {
            text = "Zkontrolovat a odeslat rozesílku"
            isEnabled = false

            setOnClickListener {
                prepareBatchConfirmation()
            }
        }

        stopBatchButton = Button(this).apply {
            text = "Zastavit další odesílání"
            isEnabled = false

            setOnClickListener {
                stopRequested = true
                isEnabled = false

                result.text =
                    "Bylo požádáno o zastavení. " +
                    "Již předané SMS nelze vzít zpět. " +
                    "Další příjemci budou přeskočeni."
            }
        }

        content.addView(heading)
        content.addView(result)
        content.addView(checkButton)

        content.addView(testHeading)
        content.addView(phoneInput)
        content.addView(messageLabel)
        content.addView(testButton)

        content.addView(batchHeading)
        content.addView(batchDescription)
        content.addView(importButton)
        content.addView(batchInfo)
        content.addView(sendBatchButton)
        content.addView(stopBatchButton)

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }

        setContentView(scrollView)

        checkPermissionAndRead()
    }

    private fun checkPermissionAndRead() {
        if (
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.READ_PHONE_STATE),
                phonePermissionRequestCode
            )

            result.text =
                "Je potřeba povolit oprávnění Telefon, " +
                "aby aplikace mohla ověřit druhý slot."

            return
        }

        showSimStatus()
        requestSmsPermissionOnFirstLaunch()
    }

    private fun requestSmsPermissionOnFirstLaunch() {
        if (
            checkSelfPermission(Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            result.text =
                result.text.toString() +
                "\n\nOprávnění SMS je již povoleno."

            return
        }

        val sim = try {
            verifiedBusinessSim()
        } catch (_: Exception) {
            null
        }

        if (sim == null) {
            result.text =
                result.text.toString() +
                "\n\nOprávnění SMS zatím nebylo vyžádáno, protože " +
                "služební SIM ve slotu 2 nelze ověřit."

            return
        }

        requestPermissions(
            arrayOf(Manifest.permission.SEND_SMS),
            smsPermissionRequestCode
        )
    }

    @Suppress("MissingPermission")
    private fun verifiedBusinessSim(): SubscriptionInfo? {
        val manager =
            getSystemService(TELEPHONY_SUBSCRIPTION_SERVICE)
                as SubscriptionManager

        val active =
            manager.activeSubscriptionInfoList ?: return null

        val secondSlot =
            active.filter { it.simSlotIndex == 1 }

        if (secondSlot.size != 1) {
            return null
        }

        val sim = secondSlot.single()

        val carrier =
            sim.carrierName?.toString().orEmpty()

        if (!carrier.contains("T-Mobile", ignoreCase = true)) {
            return null
        }

        return sim
    }

    @Suppress("MissingPermission")
    private fun showSimStatus() {
        try {
            val manager =
                getSystemService(TELEPHONY_SUBSCRIPTION_SERVICE)
                    as SubscriptionManager

            val active =
                manager.activeSubscriptionInfoList ?: emptyList()

            val businessSim =
                verifiedBusinessSim()

            val lines =
                active
                    .sortedBy { it.simSlotIndex }
                    .joinToString("\n\n") { sim ->

                        val slot =
                            sim.simSlotIndex + 1

                        val carrier =
                            sim.carrierName
                                ?.toString()
                                ?.ifBlank { "Neznámý operátor" }
                                ?: "Neznámý operátor"

                        "SIM ve slotu $slot\n" +
                            "Operátor: $carrier\n" +
                            "Subscription ID: ${sim.subscriptionId}\n" +
                            "Slot Index (Android): ${sim.simSlotIndex}"
                    }

            result.text =
                if (businessSim != null) {
                    "$lines\n\n" +
                        "OVĚŘENO: T-Mobile ve druhém slotu. " +
                        "Pro odesílání se použije pouze aktuální " +
                        "Subscription ID ${businessSim.subscriptionId}. " +
                        "První slot se nikdy nepoužije."
                } else {
                    "$lines\n\n" +
                        "NELZE OVĚŘIT služební SIM T-Mobile ve druhém slotu. " +
                        "Odesílání je zablokováno."
                }

        } catch (_: Exception) {
            result.text =
                "SIM se nepodařilo bezpečně ověřit. " +
                "Odesílání je zablokováno."
        }
    }

    private fun prepareTestSms() {
        val number =
            normalizePhone(phoneInput.text.toString())

        if (!isValidCzechPhone(number)) {
            phoneInput.error =
                "Zadej platné české telefonní číslo."

            return
        }

        if (
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.READ_PHONE_STATE),
                phonePermissionRequestCode
            )

            result.text =
                "Nejdříve je nutné povolit ověření SIM."

            return
        }

        val sim = try {
            verifiedBusinessSim()
        } catch (_: Exception) {
            null
        }

        if (sim == null) {
            result.text =
                "Služební SIM T-Mobile ve druhém slotu nelze ověřit. " +
                "SMS nebyla odeslána."

            return
        }

        if (
            checkSelfPermission(Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.SEND_SMS),
                smsPermissionRequestCode
            )

            result.text =
                "Nejdříve je nutné povolit odesílání SMS."

            return
        }

        showTestConfirmation(
            number = number,
            sim = sim
        )
    }

    private fun showTestConfirmation(
        number: String,
        sim: SubscriptionInfo
    ) {
        AlertDialog.Builder(this)
            .setTitle("Potvrdit jednu testovací SMS")
            .setMessage(
                "Odeslat na tvoje číslo:\n$number\n\n" +
                    "Zpráva:\n$testMessage\n\n" +
                    "Použije se výhradně T-Mobile ve slotu 2 " +
                    "(Subscription ID ${sim.subscriptionId})."
            )
            .setNegativeButton("Zrušit", null)
            .setPositiveButton("Odeslat testovací SMS") { _, _ ->
                try {
                    sendOneSms(
                        phone = number,
                        text = testMessage,
                        sim = sim
                    )

                    result.text =
                        "Testovací SMS byla předána Androidu " +
                        "přes služební SIM ve slotu 2."

                    Toast.makeText(
                        this,
                        "Testovací SMS byla předána přes SIM 2.",
                        Toast.LENGTH_LONG
                    ).show()

                } catch (exception: Exception) {
                    result.text =
                        "Testovací SMS se nepodařilo předat. " +
                        "Chyba: ${exception.javaClass.simpleName}."
                }
            }
            .show()
    }

    private fun openBatchFile() {
        if (sendingInProgress) {
            Toast.makeText(
                this,
                "Nejdříve dokonči nebo zastav probíhající rozesílku.",
                Toast.LENGTH_LONG
            ).show()

            return
        }

        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)

                type = "*/*"

                putExtra(
                    Intent.EXTRA_MIME_TYPES,
                    arrayOf(
                        "application/json",
                        "text/plain",
                        "application/octet-stream"
                    )
                )
            }

        startActivityForResult(
            intent,
            importRequestCode
        )
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(
            requestCode,
            resultCode,
            data
        )

        if (
            requestCode == importRequestCode &&
            resultCode == RESULT_OK
        ) {
            val uri =
                data?.data ?: return

            loadBatchFromUri(uri)
        }
    }

    private fun loadBatchFromUri(uri: Uri) {
        try {
            val jsonText =
                contentResolver
                    .openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { reader ->
                        reader.readText()
                    }
                    ?: throw IllegalArgumentException(
                        "Soubor se nepodařilo otevřít."
                    )

            val root =
                JSONObject(jsonText)

            val smsText =
                root.optString("message").trim()

            if (smsText.isBlank()) {
                throw IllegalArgumentException(
                    "Balíček neobsahuje text SMS."
                )
            }

            val recipientArray =
                root.optJSONArray("recipients")
                    ?: throw IllegalArgumentException(
                        "Balíček neobsahuje příjemce."
                    )

            val recipients =
                mutableListOf<SmsRecipient>()

            val seenPhones =
                mutableSetOf<String>()

            for (index in 0 until recipientArray.length()) {
                val item =
                    recipientArray.getJSONObject(index)

                val phone =
                    normalizePhone(
                        item.optString("phone")
                    )

                if (!isValidCzechPhone(phone)) {
                    continue
                }

                if (!seenPhones.add(phone)) {
                    continue
                }

                recipients.add(
                    SmsRecipient(
                        name =
                            item
                                .optString("name")
                                .trim()
                                .ifBlank { "Bez jména" },

                        phone = phone,

                        personalNumber =
                            item
                                .optString("personalNumber")
                                .trim()
                    )
                )
            }

            if (recipients.isEmpty()) {
                throw IllegalArgumentException(
                    "Balíček neobsahuje žádné platné české telefonní číslo."
                )
            }

            importedBatch =
                SmsBatch(
                    message = smsText,
                    recipients = recipients
                )

            val smsManager =
                SmsManager.getDefault()

            val partsPerRecipient =
                smsManager
                    .divideMessage(smsText)
                    .size

            val totalParts =
                partsPerRecipient * recipients.size

            batchInfo.text =
                "Načtená rozesílka\n\n" +
                    "Příjemci: ${recipients.size}\n" +
                    "Délka zprávy: ${smsText.length} znaků\n" +
                    "Částí SMS na příjemce: $partsPerRecipient\n" +
                    "Celkem SMS částí: $totalParts\n\n" +
                    "Text:\n$smsText"

            sendBatchButton.isEnabled = true

            result.text =
                "Rozesílka byla načtena. " +
                "Před odesláním bude znovu ověřena služební SIM " +
                "a zobrazeno závěrečné potvrzení."

        } catch (exception: Exception) {
            importedBatch = null
            sendBatchButton.isEnabled = false

            batchInfo.text =
                "Rozesílku se nepodařilo načíst."

            result.text =
                "Chyba balíčku: " +
                    (
                        exception.message
                            ?: exception.javaClass.simpleName
                    )
        }
    }

    private fun prepareBatchConfirmation() {
        if (sendingInProgress) {
            return
        }

        val batch =
            importedBatch ?: return

        if (
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.READ_PHONE_STATE),
                phonePermissionRequestCode
            )

            result.text =
                "Nejdříve je nutné povolit kontrolu SIM."

            return
        }

        if (
            checkSelfPermission(Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.SEND_SMS),
                smsPermissionRequestCode
            )

            result.text =
                "Nejdříve je nutné povolit odesílání SMS."

            return
        }

        val sim = try {
            verifiedBusinessSim()
        } catch (_: Exception) {
            null
        }

        if (sim == null) {
            result.text =
                "Služební SIM T-Mobile ve druhém slotu nelze ověřit. " +
                "Rozesílka je zablokována."

            return
        }

        @Suppress("DEPRECATION")
        val smsManager =
            SmsManager.getSmsManagerForSubscriptionId(
                sim.subscriptionId
            )

        val partsPerRecipient =
            smsManager
                .divideMessage(batch.message)
                .size

        val totalParts =
            partsPerRecipient * batch.recipients.size

        val firstRecipients =
            batch.recipients
                .take(10)
                .joinToString("\n") { recipient ->
                    "${recipient.name} · ${recipient.phone}"
                }

        val remaining =
            batch.recipients.size - 10

        val recipientPreview =
            if (remaining > 0) {
                "$firstRecipients\n... a dalších $remaining příjemců"
            } else {
                firstRecipients
            }

        AlertDialog.Builder(this)
            .setTitle("Potvrdit hromadnou rozesílku")
            .setMessage(
                "Příjemci: ${batch.recipients.size}\n" +
                    "Částí SMS na příjemce: $partsPerRecipient\n" +
                    "Celkem SMS částí: $totalParts\n\n" +
                    "Použitá SIM:\n" +
                    "T-Mobile CZ, slot 2\n" +
                    "Subscription ID ${sim.subscriptionId}\n\n" +
                    "Text:\n${batch.message}\n\n" +
                    "První příjemci:\n$recipientPreview\n\n" +
                    "Po potvrzení začne aplikace postupně " +
                    "předávat SMS Androidu. " +
                    "Již předané SMS nelze vzít zpět."
            )
            .setNegativeButton(
                "Neodesílat",
                null
            )
            .setPositiveButton(
                "Potvrdit rozesílku"
            ) { _, _ ->
                startBatchSending(
                    batch = batch,
                    sim = sim
                )
            }
            .show()
    }

    private fun startBatchSending(
        batch: SmsBatch,
        sim: SubscriptionInfo
    ) {
        if (sendingInProgress) {
            return
        }

        sendingInProgress = true
        stopRequested = false

        sendBatchButton.isEnabled = false
        stopBatchButton.isEnabled = true

        result.text =
            "Rozesílka zahájena. " +
            "Před každou další SMS aplikace znovu ověří služební SIM."

        sendNextRecipient(
            batch = batch,
            expectedSubscriptionId = sim.subscriptionId,
            index = 0,
            successful = 0,
            failed = 0
        )
    }

    private fun sendNextRecipient(
        batch: SmsBatch,
        expectedSubscriptionId: Int,
        index: Int,
        successful: Int,
        failed: Int
    ) {
        if (stopRequested) {
            finishBatch(
                total = batch.recipients.size,
                successful = successful,
                failed = failed,
                cancelled = true
            )

            return
        }

        if (index >= batch.recipients.size) {
            finishBatch(
                total = batch.recipients.size,
                successful = successful,
                failed = failed,
                cancelled = false
            )

            return
        }

        val currentSim = try {
            verifiedBusinessSim()
        } catch (_: Exception) {
            null
        }

        if (
            currentSim == null ||
            currentSim.subscriptionId !=
            expectedSubscriptionId
        ) {
            sendingInProgress = false
            stopBatchButton.isEnabled = false
            sendBatchButton.isEnabled = true

            result.text =
                "KRITICKÁ KONTROLA: služební SIM se změnila " +
                    "nebo ji nelze ověřit. Rozesílka byla zastavena.\n\n" +
                    "Úspěšně předáno: $successful\n" +
                    "Chyby: $failed\n" +
                    "Nevyřízeno: ${batch.recipients.size - index}"

            return
        }

        val recipient =
            batch.recipients[index]

        var nextSuccessful =
            successful

        var nextFailed =
            failed

        try {
            sendOneSms(
                phone = recipient.phone,
                text = batch.message,
                sim = currentSim
            )

            nextSuccessful++

            result.text =
                "Odesílání ${index + 1} z ${batch.recipients.size}\n\n" +
                    "${recipient.name}\n" +
                    "${recipient.phone}\n\n" +
                    "Předáno Androidu: $nextSuccessful\n" +
                    "Chyby: $nextFailed"

        } catch (exception: Exception) {
            nextFailed++

            result.text =
                "Odesílání ${index + 1} z ${batch.recipients.size}\n\n" +
                    "Chyba u: ${recipient.name}\n" +
                    "${recipient.phone}\n\n" +
                    "Předáno Androidu: $nextSuccessful\n" +
                    "Chyby: $nextFailed\n\n" +
                    "Detail: ${exception.javaClass.simpleName}"
        }

        handler.postDelayed(
            {
                sendNextRecipient(
                    batch = batch,
                    expectedSubscriptionId =
                        expectedSubscriptionId,
                    index = index + 1,
                    successful = nextSuccessful,
                    failed = nextFailed
                )
            },
            10000L
        )
    }

    private fun finishBatch(
        total: Int,
        successful: Int,
        failed: Int,
        cancelled: Boolean
    ) {
        sendingInProgress = false
        stopBatchButton.isEnabled = false
        sendBatchButton.isEnabled = true

        val notProcessed =
            total - successful - failed

        result.text =
            if (cancelled) {
                "Rozesílka byla zastavena.\n\n" +
                    "Předáno Androidu: $successful\n" +
                    "Chyby: $failed\n" +
                    "Nevyřízeno: $notProcessed"
            } else {
                "Rozesílka byla dokončena.\n\n" +
                    "Předáno Androidu: $successful\n" +
                    "Chyby při předání: $failed"
            }

        Toast.makeText(
            this,
            if (cancelled) {
                "Rozesílka byla zastavena."
            } else {
                "Rozesílka byla dokončena."
            },
            Toast.LENGTH_LONG
        ).show()
    }

    private fun sendOneSms(
        phone: String,
        text: String,
        sim: SubscriptionInfo
    ) {
        if (
            checkSelfPermission(Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException(
                "Chybí oprávnění SEND_SMS."
            )
        }

        if (sim.simSlotIndex != 1) {
            throw SecurityException(
                "Odesílání přes jiný než druhý slot je zakázáno."
            )
        }

        val carrier =
            sim.carrierName?.toString().orEmpty()

        if (!carrier.contains("T-Mobile", ignoreCase = true)) {
            throw SecurityException(
                "Odesílání přes jiného operátora než T-Mobile je zakázáno."
            )
        }

        @Suppress("DEPRECATION")
        val smsManager =
            SmsManager.getSmsManagerForSubscriptionId(
                sim.subscriptionId
            )

        val parts =
            smsManager.divideMessage(text)

        if (parts.size > 1) {
            smsManager.sendMultipartTextMessage(
                phone,
                null,
                parts,
                null,
                null
            )
        } else {
            smsManager.sendTextMessage(
                phone,
                null,
                text,
                null,
                null
            )
        }
    }

    private fun normalizePhone(value: String): String {
        var phone =
            value
                .replace("\u00a0", " ")
                .trim()
                .replace(
                    Regex("[^\\d+]"),
                    ""
                )

        if (phone.startsWith("00420")) {
            phone =
                "+420" + phone.substring(5)
        }

        if (phone.matches(Regex("^\\d{9}$"))) {
            phone =
                "+420$phone"
        }

        return phone
    }

    private fun isValidCzechPhone(phone: String): Boolean {
        return phone.matches(
            Regex("^\\+420\\d{9}$")
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == phonePermissionRequestCode) {
            if (
                grantResults.isNotEmpty() &&
                grantResults[0] ==
                PackageManager.PERMISSION_GRANTED
            ) {
                showSimStatus()
                requestSmsPermissionOnFirstLaunch()
            } else {
                result.text =
                    "Oprávnění k ověření SIM nebylo povoleno. " +
                    "Odesílání je zablokováno."
            }

        } else if (
            requestCode == smsPermissionRequestCode
        ) {
            if (
                grantResults.isNotEmpty() &&
                grantResults[0] ==
                PackageManager.PERMISSION_GRANTED
            ) {
                result.text =
                    result.text.toString() +
                    "\n\nOprávnění SMS bylo povoleno."
            } else {
                result.text =
                    result.text.toString() +
                    "\n\nAndroid oprávnění SMS nepovolil. " +
                    "Nic nebylo odesláno."
            }
        }
    }
}
