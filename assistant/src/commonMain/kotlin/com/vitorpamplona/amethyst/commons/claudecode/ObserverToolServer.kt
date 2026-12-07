/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.agents.AgentProviderPresets
import com.vitorpamplona.amethyst.commons.frontpage.AgentModel
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageGate
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageParams
import com.vitorpamplona.amethyst.commons.frontpage.FrontPagePrintJob
import com.vitorpamplona.amethyst.commons.frontpage.FrontPagePrinter
import com.vitorpamplona.amethyst.commons.frontpage.FrontPagePrinters
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageRun
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageSchedule
import com.vitorpamplona.amethyst.commons.frontpage.MASTHEAD
import com.vitorpamplona.amethyst.commons.frontpage.MorningScheduleView
import com.vitorpamplona.amethyst.commons.frontpage.ObserverCalendar
import com.vitorpamplona.amethyst.commons.frontpage.ObserverPrefs
import com.vitorpamplona.amethyst.commons.frontpage.ObserverStatus
import com.vitorpamplona.amethyst.commons.frontpage.PrintResult
import com.vitorpamplona.amethyst.commons.frontpage.PrintStep
import com.vitorpamplona.amethyst.commons.frontpage.SavedEdition
import com.vitorpamplona.amethyst.commons.frontpage.ScheduleState
import com.vitorpamplona.amethyst.commons.frontpage.WritePhase
import com.vitorpamplona.amethyst.commons.frontpage.WritingEffort
import com.vitorpamplona.amethyst.commons.frontpage.gateOf
import com.vitorpamplona.amethyst.commons.frontpage.isSettingsOnly
import com.vitorpamplona.amethyst.commons.frontpage.listAgentModels
import com.vitorpamplona.amethyst.commons.frontpage.observerToday
import com.vitorpamplona.amethyst.commons.frontpage.rankModels
import com.vitorpamplona.amethyst.commons.frontpage.scheduledKey
import com.vitorpamplona.amethyst.commons.model.nipFBScheduledTasks.ScheduleEdit
import com.vitorpamplona.amethyst.commons.model.nipFBScheduledTasks.SyncedSchedule
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip5aStaticWebsites.observer.ObserverParams
import com.vitorpamplona.quartz.nipFAAgentKeys.tags.AgentKeyTag
import com.vitorpamplona.quartz.nipFBScheduledTasks.ScheduledTask
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.jsoup.Jsoup
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.Volatile

/**
 * The Nostr Observer, the user's AI-written daily front page, as tools: what was printed and when,
 * printing an edition now (the Print button of The Observer screen), following its progress,
 * reading an edition's headlines, and publishing kept editions to the user's public Observer site.
 *
 * The print belongs to the account's [FrontPagePrinter] (from [printers]), not to a screen: one the
 * assistant starts shows on The Observer, and the screen's Cancel stops it. Printing spends the
 * user's AI key and publishing makes a site public, so both ask every time ([alwaysAsks]).
 *
 * [printers] is the app's `AppServices.frontPagePrinters`; null where the platform has none, and
 * then every tool says so.
 */
class ObserverToolServer(
    private val accountViewModel: BaseAccountViewModel,
    private val printers: FrontPagePrinters?,
) : HostToolServer,
    ApprovalCards {
    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    /** The account's printer: the same one The Observer screen, the shell's banner and the scheduler use. */
    private fun printer(): FrontPagePrinter? = printers?.of(account)

    /** The model and estimate the last status read, for the approval card, which can't ask the network. */
    @Volatile
    private var lastPlan: Plan? = null

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        val printer = printer() ?: return HostToolResult(UNSUPPORTED, isError = true)
        if (tool in ALWAYS_ASK && !account.isWriteable()) return readOnlyRefusal("Nothing was printed or published.")
        return when (tool) {
            STATUS -> HostToolResult(status(printer))
            GENERATE -> generate(printer)
            PROGRESS -> HostToolResult(progress(printer))
            READ -> read(printer, arguments.string("day"))
            PUBLISH -> publish(printer)
            CANCEL -> cancel(printer)
            SET_SCHEDULE -> setSchedule(arguments)
            SET_MODEL -> setModel(printer, arguments)
            else -> HostToolResult("No tool named $tool", isError = true)
        }
    }

    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        val printer = printer() ?: return null
        return when (tool) {
            GENERATE -> {
                val key = key()
                val plan = lastPlan?.takeIf { it.key == key }
                val model = nameOr(plan?.model?.let { it.name ?: it.id } ?: task()?.let(ObserverParams::model), CardKey.OBSERVER_PICKED_MODEL)
                val last = printer.editions.value.firstOrNull { it.costUsd != null }
                val estimate = plan?.estimateUsd?.let(::usdCard) ?: plan?.estimateSats?.let { satsCard(it) }
                cardOf(
                    phrase(
                        CardKey.OBSERVER_PRINT,
                        nameOr(key?.let { AgentProviderPresets.displayName(it.url) }, CardKey.YOUR_AI_KEY),
                        if (effort() == WritingEffort.DEEP) phrase(CardKey.OBSERVER_MODEL_DEEP, model) else model,
                    ),
                    estimate?.let { phrase(CardKey.OBSERVER_ESTIMATE, it) },
                    last?.costUsd?.let { phrase(CardKey.OBSERVER_LAST_COST, usdCard(it)) },
                    if (todayPaper(printer) != null) phrase(CardKey.OBSERVER_TODAY_EXISTS) else null,
                    if (task()?.let { FrontPageParams.publishing(it).publishes } == true) phrase(CardKey.OBSERVER_GOES_PUBLIC) else null,
                )
            }

            PUBLISH -> {
                val pending = publishable(printer.editions.value)
                val prefs = prefs()
                cardOf(
                    counted(CardCountKey.OBSERVER_PUBLISH, pending.size, itemsOf(pending.map { it.day })),
                    if (prefs.publish && !prefs.noticeSeen) phrase(CardKey.OBSERVER_PUBLISH_TURNS_ON) else null,
                )
            }

            // The print's progress is the model's English (progressText); the card says what stopping costs.
            CANCEL -> {
                cardOf(phrase(CardKey.OBSERVER_CANCEL))
            }

            SET_SCHEDULE -> {
                val enabled = arguments.bool("enabled")
                val time = arguments.string("time")?.let(::clockOf)
                val after =
                    CardText.Items(
                        listOfNotNull(
                            enabled?.let { phrase(if (it) CardKey.SETTING_ON else CardKey.SETTING_OFF) },
                            time?.let { phrase(CardKey.OBSERVER_AT_DEVICE_TIME, verbatim(clockText(it))) },
                        ),
                    )
                cardOf(
                    phrase(CardKey.OBSERVER_SCHEDULE_CHANGE, scheduleCard(task()), after),
                    if (enabled == true) phrase(CardKey.OBSERVER_SCHEDULE_PRIVATE) else null,
                )
            }

            SET_MODEL -> {
                val model = arguments.string("model")?.trim()?.takeIf { it.isNotEmpty() }
                val effort = arguments.string("effort")?.let(::effortOf)
                val currentModel = nameOr(task()?.let(ObserverParams::model) ?: lastPlan?.model?.id, CardKey.THE_APPS_PICK)
                cardOf(
                    model?.let { phrase(CardKey.OBSERVER_SET_MODEL, verbatim(it), currentModel) },
                    effort?.let { phrase(CardKey.OBSERVER_SET_EFFORT, effortCard(it), effortCard(effort())) },
                    phrase(CardKey.OBSERVER_SAVED_IN_SCHEDULE),
                )
            }

            else -> {
                null
            }
        }
    }

    /** [scheduleWords] for a card. */
    private fun scheduleCard(task: ScheduledTask?): CardText {
        if (task == null || isSettingsOnly(task) || task.cron == null) return phrase(CardKey.NONE)
        val at = (task.simple()?.let { clockText(it.hour to it.minute) } ?: "cron \"${task.cron}\"") + (task.tz?.let { " ($it)" } ?: "")
        return phrase(if (task.enabled) CardKey.OBSERVER_SCHEDULE_ON_AT else CardKey.OBSERVER_SCHEDULE_OFF_AT, verbatim(at))
    }

    // ---- cancel and settings -----------------------------------------------------------------

    /** The Observer screen's Cancel: stops the print running now, whoever started it. */
    private fun cancel(printer: FrontPagePrinter): HostToolResult {
        if (!printer.isBusy) return HostToolResult("Nothing is printing, so nothing was cancelled. ${progress(printer)}")
        printer.cancel()
        return HostToolResult("Cancelled the print. The edition isn't kept.")
    }

    /** The screen's morning switch ([FrontPageMorning.setEnabled]) and time picker ([FrontPageMorning.setTime]). */
    private suspend fun setSchedule(arguments: JsonObject): HostToolResult {
        val morning = printers?.morning ?: return HostToolResult(UNSUPPORTED, isError = true)
        val enabled = arguments.bool("enabled")
        val timeText = arguments.string("time")
        val time = timeText?.let { clockOf(it) ?: return HostToolResult("Give the time as HH:MM on a 24-hour clock, like 07:30.", isError = true) }
        if (enabled == null && time == null) return HostToolResult("Say whether the morning edition is on (enabled) and/or its time (HH:MM).", isError = true)
        val before = scheduleWords(task())
        if (time != null && enabled != true && task()?.takeUnless(::isSettingsOnly)?.cron == null) {
            return HostToolResult("There is no morning schedule yet, so there is no time to change: turn it on (enabled: true) with the time.", isError = true)
        }
        // Two saves, one after the other: when the second fails the first stays saved, and the answer says so.
        val saved = mutableListOf<String>()
        try {
            if (enabled != null) {
                editProblem(morning.setEnabled(account, enabled))?.let { return scheduleProblem(it, saved) }
                saved += if (enabled) "turned on" else "turned off"
            }
            if (time != null) {
                editProblem(morning.setTime(account, time.first, time.second))?.let { return scheduleProblem(it, saved) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the Observer's schedule", e)
            return scheduleProblem("Not saved: ${e.message ?: e::class.simpleName}.", saved)
        }
        return HostToolResult("Saved. Morning edition: $before → ${scheduleWords(task())}.")
    }

    /** [problem], and what was saved before it, if anything: that part stays saved. */
    private fun scheduleProblem(
        problem: String,
        saved: List<String>,
    ): HostToolResult {
        val already = if (saved.isEmpty()) "" else " Already saved before that: the morning edition was ${saved.joinToString()}. Morning edition now: ${scheduleWords(task())}."
        return HostToolResult(problem + already, isError = true)
    }

    /** The print view's model picker ([FrontPageMorning.setSettings]) and effort switch ([FrontPageMorning.setEffort]). */
    private suspend fun setModel(
        printer: FrontPagePrinter,
        arguments: JsonObject,
    ): HostToolResult {
        val morning = printers?.morning ?: return HostToolResult(UNSUPPORTED, isError = true)
        val model = arguments.string("model")?.trim()?.takeIf { it.isNotEmpty() }
        val effortText = arguments.string("effort")
        val effort = effortText?.let { effortOf(it) ?: return HostToolResult("effort is standard or deep.", isError = true) }
        if (model == null && effort == null) return HostToolResult("Give the model, the effort (standard or deep), or both.", isError = true)
        val key = key()
        if (model != null) {
            if (key == null) return HostToolResult(gateLine(FrontPageGate.NO_KEY), isError = true)
            // The models the screen's picker offers: the ones the key's endpoint lists, best first.
            val offered =
                try {
                    rankModels(accountViewModel.httpClientBuilder.listAgentModels(key).map { it.id })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not list the AI endpoint's models", e)
                    return HostToolResult("Couldn't list the models of ${AgentProviderPresets.displayName(key.url)}, so none was picked. Try again later.", isError = true)
                }
            if (model !in offered) {
                return HostToolResult(
                    "${AgentProviderPresets.displayName(key.url)} doesn't offer $model. It offers: ${offered.take(MAX_MODELS).joinToString(", ")}" +
                        (if (offered.size > MAX_MODELS) ", and ${offered.size - MAX_MODELS} more" else "") + ".",
                    isError = true,
                )
            }
        }
        try {
            if (model != null && key != null) {
                orNullUnlessCancelled { printer.memory.set(key.url, model) }
                editProblem(morning.setSettings(account, model, key))?.let { return HostToolResult(it, isError = true) }
            }
            effort?.let { editProblem(morning.setEffort(account, it))?.let { problem -> return HostToolResult(problem, isError = true) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the Observer's settings", e)
            return HostToolResult("Not saved: ${e.message ?: e::class.simpleName}.", isError = true)
        }
        lastPlan = null
        return HostToolResult(
            "Saved: " +
                listOfNotNull(model?.let { "The Observer prints with $it" }, effort?.let { "${effortWord(it)} effort" }).joinToString(", ") +
                ". Every app of yours prints with it.",
        )
    }

    /** The morning schedule in words: off, or on at its time and zone. */
    private fun scheduleWords(task: ScheduledTask?): String {
        if (task == null || isSettingsOnly(task) || task.cron == null) return "none"
        val at = task.simple()?.let { clockText(it.hour to it.minute) } ?: "cron \"${task.cron}\""
        return (if (task.enabled) "on" else "off") + ", at $at" + (task.tz?.let { " ($it)" } ?: "")
    }

    // ---- status ------------------------------------------------------------------------------

    private suspend fun status(printer: FrontPagePrinter): String {
        orNullUnlessCancelled { printer.refresh() }
        val key = key()
        val gate = gateOf(key, account.trustProviderList.liveUserRankProvider.value != null, printer.boundary)
        val schedule = scheduleView(printer)
        val calendar = schedule?.let { ObserverCalendar.forSchedule(it) } ?: ObserverCalendar.DEVICE
        val today = observerToday(printer.editions.value, TimeUtils.now(), calendar)
        return buildString {
            appendLine(gateLine(gate))
            if (key != null) {
                val plan = plan(printer, key)
                append("Writes with ${AgentProviderPresets.displayName(key.url)}")
                plan?.model?.let { append(", model ${it.name ?: it.id}") }
                if (effort() == WritingEffort.DEEP) append(", deep effort")
                plan?.estimateUsd?.let { append("; one edition costs about ${usd(it)}") } ?: plan?.estimateSats?.let { append("; one edition costs about $it sats") }
                appendLine(".")
            }
            appendLine(
                today.paper?.let { "Today's paper (${today.day}) is printed: ${editionLine(it)}" }
                    ?: "No paper printed today (${today.day}).",
            )
            if (today.past.isNotEmpty()) {
                appendLine("Earlier editions, newest first:")
                today.past.take(MAX_EDITIONS).forEach { appendLine("- ${editionLine(it.edition)}") }
            }
            appendLine("Now: " + progress(printer))
            schedule?.let { appendLine(scheduleLine(it)) }
            appendLine(publishLine(printer))
        }.trim()
    }

    private fun gateLine(gate: FrontPageGate): String =
        when (gate) {
            FrontPageGate.READY -> "Ready to print."
            FrontPageGate.NO_KEY -> "Can't print: there is no AI key. The user adds one in The Observer's setup (or Settings › AI keys)."
            FrontPageGate.NO_LENS -> "Can't print: no ranking provider (a trusted-assertions \"lens\") is chosen. The user picks one in The Observer's setup."
            FrontPageGate.UNSUPPORTED -> "Can't print on this platform: it can't check the page yet."
        }

    private fun scheduleLine(view: MorningScheduleView): String =
        when (view.state) {
            ScheduleState.LOADING -> {
                "Schedule: not read yet."
            }

            ScheduleState.NOT_SET_UP -> {
                "Schedule: none. The user can turn on a morning edition on The Observer."
            }

            ScheduleState.CANT_DECRYPT -> {
                "Schedule: the signer hasn't opened it (open The Observer to unlock it)."
            }

            else -> {
                val next =
                    view.cron?.takeIf { view.enabled && !view.settingsOnly }?.let { cron ->
                        FrontPageSchedule(enabled = true, cron = cron, zone = view.zone).nextRun(TimeUtils.now())
                    }
                buildString {
                    append("Schedule: ")
                    append(if (view.enabled && !view.settingsOnly) "on" else "off")
                    view.cron?.let { append(", cron \"$it\"") }
                    view.zone?.let { append(" in $it") }
                    next?.let { append(", next ${dateOf(it)}") }
                    append(if (view.printsHere) ", printed from this device" else ", not printed from this device")
                    view.runner?.let { append(", printed by ${account.cache.getOrCreateUser(it).toBestDisplayName()}") }
                    view.lastRan?.let { append(", last ran ${dateOf(it)}") }
                    view.missedSince?.let { append(". A due edition didn't print (last one ${dateOf(it)})") }
                    append(".")
                }
            }
        }

    private fun publishLine(printer: FrontPagePrinter): String {
        if (!printer.canPublish) return "Publishing: not available on this platform."
        val prefs = prefs()
        val site = printer.site.value?.let { " Site: " + NAddress.create(it.kind, it.pubKey, it.dTag(), null) + "." } ?: ""
        val state =
            when {
                !prefs.publish -> "off (kept editions stay on this device)"
                !prefs.noticeSeen -> "on, but the user hasn't confirmed a public site yet"
                else -> "on: each clean edition goes to the user's public Observer site"
            }
        val pending = publishable(printer.editions.value).size
        return "Publishing: $state. Last publish: ${observerLine(printer.observer.value)}." +
            (if (pending > 0) " ${plural(pending, "edition")} not on the site yet." else "") + site
    }

    // ---- print -------------------------------------------------------------------------------

    private suspend fun generate(printer: FrontPagePrinter): HostToolResult {
        val key = key()
        val gate = gateOf(key, account.trustProviderList.liveUserRankProvider.value != null, printer.boundary)
        if (gate != FrontPageGate.READY || key == null) return HostToolResult(gateLine(gate), isError = true)
        if (printer.isBusy) return HostToolResult("An edition is printing already: ${progress(printer)} Call $PROGRESS_NAME to follow it.", isError = true)
        // The model the Print button and the morning run use: the schedule's, else this install's, else the best listed.
        val model =
            printer.chooseModel(key, task()?.let(ObserverParams::model))
                ?: return HostToolResult("No model could be chosen for ${AgentProviderPresets.displayName(key.url)}. The user picks one on The Observer.", isError = true)
        // Effort null: the schedule's, as the screen prints with.
        if (!printer.print(key, model)) return HostToolResult("Another print took the press first. ${progress(printer)}", isError = true)
        return HostToolResult(
            "Started printing The Nostr Observer with ${model.name ?: model.id}. It takes a few minutes: call $PROGRESS_NAME to follow it. " +
                "It shows on The Observer screen too, where the user can cancel it.",
        )
    }

    private fun progress(printer: FrontPagePrinter): String = progressText(printer.run.value, printer.job.value, printer.observer.value, TimeUtils.now())

    // ---- read --------------------------------------------------------------------------------

    private suspend fun read(
        printer: FrontPagePrinter,
        day: String?,
    ): HostToolResult {
        orNullUnlessCancelled { printer.refresh() }
        val kept = printer.editions.value
        if (kept.isEmpty()) return HostToolResult("No edition has been printed yet. $GENERATE_NAME prints one.")
        val edition =
            if (day.isNullOrBlank() || day.equals("today", ignoreCase = true) || day.equals("latest", ignoreCase = true)) {
                kept.first()
            } else {
                kept.firstOrNull { it.day == day.trim() } ?: return HostToolResult("No edition for $day. Kept: ${kept.take(MAX_EDITIONS).joinToString { it.day }}.", isError = true)
            }
        val html =
            try {
                printer.html(edition.day)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not read the edition of ${edition.day}", e)
                null
            } ?: return HostToolResult("The edition of ${edition.day} can't be read: it isn't on this device or on any server.", isError = true)
        val sections = sectionsOf(html)
        return HostToolResult(
            buildString {
                appendLine(editionLine(edition))
                if (sections.isEmpty()) append("No headlines found on the page.") else append(sections.joinToString("\n"))
                append("\n\nopen_screen FrontPage with {\"day\":\"${edition.day}\"} shows the whole page.")
            },
        )
    }

    // ---- publish -----------------------------------------------------------------------------

    private suspend fun publish(printer: FrontPagePrinter): HostToolResult {
        if (!printer.canPublish) return HostToolResult("This platform doesn't publish Observer sites.", isError = true)
        val prefs = prefs()
        if (!prefs.publish) return HostToolResult("Publishing is off in The Observer's settings. The user turns it on there (open_screen FrontPage).", isError = true)
        val pending = publishable(printer.editions.value)
        if (pending.isEmpty()) return HostToolResult("Nothing to publish: every edition printed here is on the site already (or names the user's place, and stays private).")
        // What this call did, not printer.observer: that may still hold an earlier publish's status.
        val outcome =
            if (prefs.noticeSeen) {
                printer.publishPending()
            } else {
                // The screen's "Publish" on its one-time notice: the yes is saved for every device, then the kept papers go out.
                val yes = ObserverPrefs(publish = true, noticeSeen = true)
                try {
                    printer.setObserverPrefs(yes)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not save the publishing choice", e)
                }
                printer.publishPending(answered = yes)
            }
        return when (outcome) {
            is ObserverStatus.Published -> HostToolResult("Published ${plural(pending.size, "edition")} to the user's Observer site." + publishLine(printer).substringAfter("Site:", "").let { if (it.isBlank()) "" else " Site:$it" })
            is ObserverStatus.Failed -> HostToolResult("The publish failed: ${observerLine(outcome)}. Nothing new is on the site.", isError = true)
            null -> HostToolResult("Nothing was published: there was nothing left to send, or publishing is off. Last publish: ${observerLine(printer.observer.value)}.", isError = true)
            else -> HostToolResult("The publish didn't finish: ${observerLine(outcome)}.", isError = true)
        }
    }

    // ---- helpers -----------------------------------------------------------------------------

    private fun task(): ScheduledTask? = (account.observerSchedule.flow.value as? SyncedSchedule.Readable)?.task

    private fun key(): AgentKeyTag? = scheduledKey(task(), account.agentKeys.flow.value)

    private fun effort(): WritingEffort = FrontPageParams.effort(task())

    private fun prefs(): ObserverPrefs = FrontPageParams.publishing(task())

    private fun todayPaper(printer: FrontPagePrinter): SavedEdition? = observerToday(printer.editions.value, TimeUtils.now(), ObserverCalendar.DEVICE).paper

    /** The model a print would use now and what it would cost; remembered for the approval card. */
    private suspend fun plan(
        printer: FrontPagePrinter,
        key: AgentKeyTag,
    ): Plan? {
        val model =
            try {
                printer.chooseModel(key, task()?.let(ObserverParams::model))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not list the AI endpoint's models", e)
                null
            } ?: return null
        val effort = effort()
        return Plan(key, model, printer.estimate(model, effort), printer.estimateSats(model, effort)).also { lastPlan = it }
    }

    private suspend fun scheduleView(printer: FrontPagePrinter): MorningScheduleView? {
        val morning = printers?.morning ?: return null
        return try {
            withTimeoutOrNull(SCHEDULE_WAIT_MS) { morning.view(account, printer.sites).first() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the Observer's schedule", e)
            null
        }
    }

    private class Plan(
        val key: AgentKeyTag,
        val model: AgentModel,
        val estimateUsd: Double?,
        val estimateSats: Long?,
    )

    companion object {
        const val NAME = "amethyst-observer"
        const val STATUS = "observer_status"
        const val GENERATE = "generate_observer"
        const val PROGRESS = "observer_progress"
        const val READ = "read_observer_edition"
        const val PUBLISH = "publish_observer"
        const val CANCEL = "cancel_observer"
        const val SET_SCHEDULE = "set_observer_schedule"
        const val SET_MODEL = "set_observer_model"
        private const val GENERATE_NAME = GENERATE
        private const val PROGRESS_NAME = PROGRESS
        private const val TAG = "ObserverToolServer"

        /** Spends the user's AI key, makes their editions public, stops a paid print, or rewrites the synced schedule. */
        val ALWAYS_ASK = setOf(GENERATE, PUBLISH, CANCEL, SET_SCHEDULE, SET_MODEL)

        private const val MAX_MODELS = 20

        private val CLOCK = Regex("^\\s*(\\d{1,2})[:h.](\\d{2})\\s*$")

        /** `07:30`, `7:30`, `19h05` → hour and minute; null when it isn't a 24-hour time. */
        fun clockOf(text: String): Pair<Int, Int>? {
            val match = CLOCK.matchEntire(text) ?: return null
            val hour = match.groupValues[1].toInt()
            val minute = match.groupValues[2].toInt()
            return if (hour in 0..23 && minute in 0..59) hour to minute else null
        }

        fun clockText(time: Pair<Int, Int>): String = String.format(Locale.ENGLISH, "%02d:%02d", time.first, time.second)

        /** `standard` or `deep`, as the print view's switch offers them; null for anything else. */
        fun effortOf(text: String): WritingEffort? =
            when (text.trim().lowercase()) {
                "standard", "normal", "default" -> WritingEffort.STANDARD
                "deep" -> WritingEffort.DEEP
                else -> null
            }

        fun effortWord(effort: WritingEffort) = effort.name.lowercase()

        fun effortCard(effort: WritingEffort): CardText =
            phrase(
                when (effort) {
                    WritingEffort.STANDARD -> CardKey.EFFORT_STANDARD
                    WritingEffort.DEEP -> CardKey.EFFORT_DEEP
                },
            )

        /** A dollar amount for a card: `$0.42`, or "under $0.01". */
        fun usdCard(value: Double): CardText = if (value < 0.01) phrase(CardKey.UNDER_A_CENT) else verbatim("$" + String.format(Locale.ENGLISH, "%.2f", value))

        /** Why a schedule edit didn't save, in words; null when it did (or needed no write). */
        fun editProblem(outcome: ScheduleEdit?): String? =
            when (outcome) {
                null, ScheduleEdit.Unchanged, is ScheduleEdit.Saved -> null
                ScheduleEdit.Unreachable -> "Not saved: not enough of your relays answered. Check them with test_relays and try again."
                ScheduleEdit.NotAccepted -> "Only some of your relays took the change, so your other devices may not see it. Try again."
                ScheduleEdit.Unreadable -> "Not saved: the current schedule can't be read here (open The Observer to unlock it)."
                ScheduleEdit.CannotSign -> "Not saved: the signer didn't sign or encrypt the schedule."
                ScheduleEdit.NoWriteRelays -> "Not saved: you have no outbox relays to keep the schedule on. Add one first."
                ScheduleEdit.NotExpressible -> "Not saved: that time can't be one time in the schedule's zone that day (a clock change). Pick another."
                ScheduleEdit.NoZone -> "Not saved: this device can't tell its time zone."
            }

        val READ_ONLY_TOOLS = listOf(STATUS, PROGRESS, READ)

        private const val MAX_EDITIONS = 7
        private const val MAX_SECTIONS = 30
        private const val LEDE_CHARS = 160
        private const val SCHEDULE_WAIT_MS = 5_000L

        private const val UNSUPPORTED = "The Nostr Observer isn't available in this app."

        private val DATE = DateTimeFormatter.ofPattern("EEE MMM d, HH:mm", Locale.ENGLISH)

        /** The kept editions [FrontPagePrinter.publishPending] would put on the site: printed here, checked, not there yet, naming no place. */
        fun publishable(kept: List<SavedEdition>): List<SavedEdition> = kept.filter { !it.published && it.sha256 != null && it.printedBy == null && !it.namesPlace && !it.byRunner }

        /** One edition: its day, headline, model, size and cost, and whether it is on the public site. */
        fun editionLine(edition: SavedEdition): String =
            buildString {
                append(edition.day)
                edition.headline?.let { append(" — “$it”") }
                if (edition.model.isNotBlank()) append(" · ${edition.model}")
                if (edition.posts > 0) append(" · ${edition.posts} posts read")
                edition.costUsd?.let { append(" · cost ${usd(it)}") }
                when {
                    edition.byRunner -> append(" · printed by the user's Assistant")
                    edition.printedBy != null -> append(" · printed on another device")
                }
                if (edition.published) append(" · on the public site")
            }

        /** Where a print is, or how the last one ended, in words. */
        fun progressText(
            run: FrontPageRun,
            job: FrontPagePrintJob?,
            observer: ObserverStatus,
            now: Long,
        ): String {
            val since = job?.takeIf { it.running }?.startedAt?.let { " (started ${elapsed(now - it)} ago)" } ?: ""
            return when (run) {
                FrontPageRun.Idle -> {
                    if (observer == ObserverStatus.Publishing) "Publishing the new edition to the Observer site." else "Nothing is printing."
                }

                FrontPageRun.Cancelled -> {
                    "The last print was cancelled."
                }

                is FrontPageRun.Running -> {
                    "Printing$since: " +
                        when (val step = run.step) {
                            PrintStep.Probe -> {
                                "checking that the user's rankings are ready."
                            }

                            is PrintStep.Pull -> {
                                "reading posts, desk ${step.desksDone} of ${step.desksTotal}, ${step.events} posts so far."
                            }

                            is PrintStep.Write -> {
                                "the AI is " +
                                    when (step.phase) {
                                        WritePhase.PLANNING -> "planning the page"
                                        WritePhase.WAITING -> "about to answer"
                                        WritePhase.THINKING -> "thinking"
                                        WritePhase.WRITING -> "writing" + (step.section?.let { " “$it”" } ?: "")
                                        WritePhase.ALL_AT_ONCE -> "writing the page"
                                    } + (if (step.round > 1) " (repair round ${step.round})" else "") +
                                    (if (step.chars > 0) ", ${step.chars} characters so far" else "") + "."
                            }

                            is PrintStep.Check -> {
                                "checking quotes, pictures and links."
                            }
                        }
                }

                is FrontPageRun.Done -> {
                    when (val result = run.result) {
                        is PrintResult.Printed -> {
                            "The last print finished: “${result.headline ?: "untitled"}”." +
                                when (observer) {
                                    ObserverStatus.AwaitingConsent -> " It is kept on this device; publish_observer puts it on the public site, once the user agrees."
                                    ObserverStatus.Publishing -> " Publishing it to the Observer site now."
                                    else -> ""
                                }
                        }

                        is PrintResult.NotReady -> {
                            "The last print stopped: the user's rankings aren't ready yet. Try again later."
                        }

                        is PrintResult.Refused -> {
                            "The last print failed its checks (${plural(result.violations.size, "problem")}): nothing was kept. Printing again usually works."
                        }
                    }
                }

                is FrontPageRun.Failed -> {
                    "The last print failed: " +
                        run.failure.name
                            .lowercase()
                            .replace('_', ' ') +
                        (run.status?.let { " (HTTP $it)" } ?: "") +
                        (run.providerSaid.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "") +
                        (run.shortfallSats?.let { ", $it sats short" } ?: "") +
                        (run.resumesAt?.let { ", the key works again ${dateOf(it)}" } ?: "") + "."
                }
            }
        }

        private fun observerLine(status: ObserverStatus): String =
            when (status) {
                ObserverStatus.Idle -> "none this session"
                ObserverStatus.AwaitingConsent -> "waiting for the user to agree to a public site"
                ObserverStatus.Publishing -> "in progress"
                is ObserverStatus.Published -> "published ${dateOf(status.at)}"
                is ObserverStatus.Failed -> "failed (${status.reason.name.lowercase().replace('_', ' ')})"
            }

        /** The page's headlines, each with the start of the paragraph after it; the masthead isn't one. */
        fun sectionsOf(html: String): List<String> =
            Jsoup
                .parse(html)
                .select("h1, h2, h3")
                .mapNotNull { heading ->
                    val title = oneLine(heading.text())
                    if (title.isEmpty() || title.equals(MASTHEAD, ignoreCase = true)) return@mapNotNull null
                    val lede =
                        heading
                            .nextElementSiblings()
                            .firstOrNull { it.tagName() == "p" }
                            ?.text()
                            ?.let(::oneLine)
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { if (it.length > LEDE_CHARS) it.take(LEDE_CHARS) + "…" else it }
                    val indent = if (heading.tagName() == "h3") "  - " else "- "
                    indent + title + (lede?.let { ": $it" } ?: "")
                }.take(MAX_SECTIONS)

        private fun usd(value: Double): String = if (value < 0.01) "under $0.01" else "$" + String.format(Locale.ENGLISH, "%.2f", value)

        private fun dateOf(epochSec: Long): String = DATE.format(Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()))

        private fun elapsed(seconds: Long): String = if (seconds < 60) "${seconds.coerceAtLeast(0)} s" else "${seconds / 60} min ${seconds % 60} s"

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val EMPTY = """{"type":"object","properties":{}}"""

        val TOOLS =
            listOf(
                HostTool(
                    STATUS,
                    "Reads The Nostr Observer's state: whether it can print (AI key, ranking provider), the model and cost of one edition, today's paper and the last editions with their headlines, a print in progress, the morning schedule and publishing.",
                    schema(EMPTY),
                ),
                HostTool(
                    GENERATE,
                    "Prints a new edition of The Nostr Observer now, as The Observer's Print button does: reads today's posts, has the user's AI key write the page and checks it. Takes minutes and costs AI credits; the user approves it. Call observer_status first.",
                    schema(EMPTY),
                ),
                HostTool(PROGRESS, "Says where the print in progress is (reading posts, writing, checking, publishing), or how the last one ended.", schema(EMPTY)),
                HostTool(
                    READ,
                    "Reads an edition's headlines, each with the start of its story. Today's (or the latest) by default.",
                    schema("""{"type":"object","properties":{"day":{"type":"string","description":"The edition's day, yyyy-MM-dd, as observer_status lists it"}}}"""),
                ),
                HostTool(
                    PUBLISH,
                    "Publishes the kept editions that aren't there yet to the user's public Observer site (a Nostr website). The user approves it; it also confirms publishing for later editions.",
                    schema(EMPTY),
                ),
                HostTool(
                    CANCEL,
                    "Stops the print running now, as The Observer's Cancel does: the user's or the morning's. The AI's work so far is still billed. The user approves it.",
                    schema(EMPTY),
                ),
                HostTool(
                    SET_SCHEDULE,
                    "Turns The Observer's morning edition on or off for all the user's devices and/or sets its time (on this device's clock), as the screen's schedule controls do. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"enabled":{"type":"boolean","description":"Whether a new edition prints every morning"},"time":{"type":"string","description":"When, as HH:MM on a 24-hour clock"}}}""",
                    ),
                ),
                HostTool(
                    SET_MODEL,
                    "Picks the AI model The Observer writes with (one the user's AI key offers) and/or the writing effort (standard or deep, which costs more), as the print view does; saved for every app. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"model":{"type":"string","description":"The model id, as the AI key's endpoint lists it"},"effort":{"type":"string","enum":["standard","deep"]}}}""",
                    ),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "You can run The Nostr Observer, the user's AI-written daily front page (amethyst-observer): observer_status, generate_observer to print an " +
                        "edition, observer_progress, cancel_observer, read_observer_edition, publish_observer, and set_observer_schedule / set_observer_model " +
                        "for the morning edition and the model. Printing takes minutes and is billed to the user's AI key: check observer_status and say the " +
                        "cost before asking to print.",
            )
    }
}
