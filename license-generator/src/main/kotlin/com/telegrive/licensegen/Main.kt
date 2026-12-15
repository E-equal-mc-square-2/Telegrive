package com.telegrive.licensegen

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

fun main(args: Array<String>) {
    val homeDir = File(System.getProperty("user.home"), ".telegrive-owner")
    val manager = OwnerLicenseManager(homeDir)
    val json = Json { prettyPrint = true }

    if (args.isEmpty()) {
        printUsage()
        return
    }

    val passphrase = System.getenv("TELEGRIVE_OWNER_PASSPHRASE")
        ?: run {
            print("Enter owner master passphrase: ")
            readlnOrNull().orEmpty()
        }

    when (args[0]) {
        "init-keys" -> {
            val pub = manager.generateAndStoreKeyPair(passphrase)
            println("Ed25519 Keypair generated and stored encrypted at ${homeDir.absolutePath}")
            println("Set this PUBLIC verification key in .env / AI Studio Secrets:")
            println("TELEGRIVE_LICENSE_PUBLIC_KEY=$pub")
        }
        "issue" -> {
            require(args.size >= 7) {
                "Usage: issue <telegramUserId> <quotaGb> <planName> <MONTHLY|YEARLY|CUSTOM> <durationDays> <amountMmk> [paymentRef]"
            }
            val uid = args[1].toLong()
            val quotaGb = args[2].toLong()
            val planName = args[3]
            val type = PlanType.valueOf(args[4].uppercase())
            val days = args[5].toInt()
            val amount = args[6].toLong()
            val ref = args.getOrNull(7) ?: "Telegram Manual Payment"
            val rec = manager.issueLicense(
                passphrase = passphrase,
                telegramUserId = uid,
                quotaBytes = quotaGb * 1024L * 1024L * 1024L,
                planName = planName,
                planType = type,
                durationDays = days,
                paymentAmountMmk = amount,
                paymentReference = ref
            )
            println("Issued License ID: ${rec.certificate.payload.licenseId}")
            println("Customer TGV1 Token (send to customer):")
            println(manager.exportToken(rec.certificate))
        }
        "renew" -> {
            require(args.size >= 6) {
                "Usage: renew <previousLicenseId> <MONTHLY|YEARLY|CUSTOM> <durationDays> <amountMmk> <paymentRef>"
            }
            val rec = manager.renewLicense(
                passphrase = passphrase,
                previousLicenseId = args[1],
                planType = PlanType.valueOf(args[2].uppercase()),
                durationDays = args[3].toInt(),
                paymentAmountMmk = args[4].toLong(),
                paymentReference = args[5]
            )
            println("Issued Renewal License ID: ${rec.certificate.payload.licenseId}")
            println(manager.exportToken(rec.certificate))
        }
        "list" -> {
            val records = manager.listRecords(passphrase)
            records.forEach { rec ->
                val p = rec.certificate.payload
                println("${p.licenseId} | UID=${p.telegramUserId} | ${p.planName} | ${rec.paymentAmountMmk} MMK | revoked=${rec.revoked}")
            }
        }
        "revoke" -> {
            require(args.size >= 2) { "Usage: revoke <licenseId>" }
            val list = manager.revokeAndExportList(passphrase, args[1])
            println(json.encodeToString(list))
        }
        "backup" -> {
            require(args.size >= 2) { "Usage: backup <outputFilePath>" }
            manager.exportBackup(passphrase, File(args[1]))
            println("Encrypted owner ledger backed up to ${args[1]}")
        }
        else -> printUsage()
    }
}

private fun printUsage() {
    println(
        """
        Telegrive Owner License Generator (Private Signing Tool - Outside Customer App)
        Commands:
          init-keys
          issue <telegramUserId> <quotaGb> <planName> <MONTHLY|YEARLY|CUSTOM> <durationDays> <amountMmk> [paymentRef]
          renew <previousLicenseId> <MONTHLY|YEARLY|CUSTOM> <durationDays> <amountMmk> <paymentRef>
          list
          revoke <licenseId>
          backup <outputFilePath>
        """.trimIndent()
    )
}
