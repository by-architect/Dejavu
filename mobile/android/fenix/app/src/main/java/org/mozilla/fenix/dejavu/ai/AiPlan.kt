/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import java.util.UUID
import mozilla.components.browser.state.state.ContainerState
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.actions.RecipientKind
import org.mozilla.fenix.dejavu.backup.BackupContainer
import org.mozilla.fenix.dejavu.backup.BackupTab
import org.mozilla.fenix.dejavu.containers.ContainerColor
import org.mozilla.fenix.dejavu.workspaces.MAX_FOLDER_DEPTH
import org.mozilla.fenix.dejavu.workspaces.PinPlacement
import org.mozilla.fenix.dejavu.workspaces.PinSource
import org.mozilla.fenix.dejavu.workspaces.SplitOrientation
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.dejavu.workspaces.WorkspaceTheme

internal data class WhatsAppDraft(val links: List<Pair<String, String>>, val phone: String?)

internal data class AiPlan(
    val before: AiSnapshot,
    val after: AiSnapshot,
    val changes: String,
    val draft: WhatsAppDraft?,
)

internal class AiPreview(private val browser: AiContext, private val string: (Int) -> String) {
    private val before = browser.snapshot
    private val repository = WorkspaceRepository.preview(before.state)
    private val state get() = repository.state.value
    private val spaces = browser.workspaces.toMutableMap()
    private val items = browser.items.toMutableMap()
    private val tabs = browser.tabs.toMutableMap()
    private val containers = browser.containers.toMutableMap()
    private val pages = before.tabs.toMutableList()
    private val records = before.containers.toMutableList()
    private val settings = before.settings.toMutableMap()
    private var selected = before.selected
    private var draft: WhatsAppDraft? = null
    private val changes = mutableListOf<String>()

    fun plan(actions: JSONArray): AiPlan? {
        if (actions.length() == 0) return null
        require(actions.length() <= 64)
        for (index in 0 until actions.length()) {
            val action = actions.getJSONObject(index)
            val op = action.text("op")
            require(action.keys().asSequence().all { it == "op" || it in fields.getValue(op) })
            val line = when (op) {
                "createWorkspace", "editWorkspace", "selectWorkspace", "deleteWorkspace", "reorderWorkspace" ->
                    workspace(op, action)
                "createContainer", "editContainer", "deleteContainer" -> container(op, action)
                "createFolder", "move" -> move(op, action)
                "reorderItems" -> reorderItems(action)
                "renameItem", "toggleFolder", "unpackFolder", "removeItems", "colorFolder" -> item(op, action)
                "replacePin", "resetPin", "reopenPin" -> pinnedTab(op, action)
                "setting" -> setting(action)
                "open" -> openTab(action)
                else -> tabOperation(op, action)
            }
            changes.add("• " + line.replace(Regex("[\\p{Cc}\\p{Cf}]"), " "))
        }
        val after = AiSnapshot(
            state,
            pages.map { it.copy(workspaceId = state.workspaceOf(it.id)) },
            records.toList(),
            settings.toMap(),
            selected,
        )
        if (before == after && draft == null) return null
        require(after.tabs.all { it.workspaceId in after.editable })
        return AiPlan(before, after, changes.joinToString("\n"), draft)
    }

    private fun JSONObject.text(key: String): String =
        (get(key) as String).trim().also { require(it.length in 1..120 && it.none(Char::isISOControl)) }

    private fun JSONObject.alias(map: MutableMap<String, String>, id: String) {
        if (!has("as")) return
        val key = text("as")
        require(key != "none" && key !in spaces && key !in containers && key !in tabs && key !in items)
        map[key] = id
    }

    private fun JSONObject.ids(key: String, refs: Map<String, String>, allowEmpty: Boolean = false): List<String> {
        if (!has(key)) return emptyList()
        val array = getJSONArray(key)
        if (allowEmpty && array.length() == 0) return emptyList()
        require(array.length() in 1..refs.size)
        return List(array.length()) { refs.getValue(array.get(it) as String) }.also { require(it.distinct() == it) }
    }

    private fun JSONObject.workspace() = state.workspaces.single { it.id == spaces.getValue(text("workspace")) }
    private fun JSONObject.containerId() = text("container").takeUnless { it == "none" }?.let(containers::getValue)
    private fun containerName(id: String?) = records.singleOrNull { it.contextId == id }?.name
        ?: string(R.string.dejavu_workspace_no_container)

    private fun describe(action: Int, details: String) = "${string(action)} · $details"
    private fun page(id: String) = pages.single { it.id == id }
    private fun pin(id: String) = state.pins.single { it.id == id }
    private fun label(page: BackupTab) =
        (state.tabTitles[page.id] ?: page.title).take(80) + " (" + webHost(page.url) + ")"

    private fun workspace(op: String, a: JSONObject): String {
        val old = if (op == "createWorkspace") null else a.workspace()
        if (old != null) {
            when (op) {
                "selectWorkspace" -> {
                    repository.selectWorkspace(old.id)
                    return describe(R.string.dejavu_ai_show_workspace, old.name)
                }
                "deleteWorkspace" -> {
                    val index = state.workspaces.indexOf(old)
                    require(state.workspaces.size > 1)
                    require(state.assignments.none { (id, space) -> space == old.id && pages.none { it.id == id } })
                    val target = state.workspaces[if (index > 0) index - 1 else 1]
                    require(target.id in spaces.values)
                    repository.deleteWorkspace(old.id)
                    spaces.values.remove(old.id)
                    settings.remove("sort.${old.id}")
                    settings.remove("collapsePins.${old.id}")
                    return describe(R.string.dejavu_workspace_delete, "${old.name} → ${target.name}")
                }
                "reorderWorkspace" -> {
                    val index = a.get("index") as Int
                    val visible = state.workspaces.filter { it.id in spaces.values }.toMutableList()
                    require(index in visible.indices)
                    visible.remove(old)
                    visible.add(index, old)
                    repository.update { current ->
                        val order = visible.iterator()
                        current.copy(workspaces = current.workspaces.map {
                            if (it.id in spaces.values) order.next() else it
                        }) to Unit
                    }
                    return describe(R.string.dejavu_ai_move_workspace, "${old.name} → ${index + 1}")
                }
            }
        }
        val name = if (a.has("name")) a.text("name") else requireNotNull(old).name
        val container = if (a.has("container")) a.containerId() else old?.containerId
        val icon = if (a.has("icon")) a.text("icon").also { require(it.length <= 16) } else old?.icon
        val history = if (a.has("history")) a.get("history") as Boolean else old?.savesHistory ?: true
        val theme = if (a.has("colors")) {
            parseColors(a.text("colors")).takeIf { it.isNotEmpty() }?.let { colors ->
                old?.theme?.copy(colors = colors) ?: WorkspaceTheme(colors)
            }
        } else old?.theme
        if (old == null) {
            val id = repository.addWorkspace(name, container, icon, theme, savesHistory = history)
            a.alias(spaces, id)
            settings["sort.$id"] = "manual"
            settings["collapsePins.$id"] = "false"
        } else {
            repository.updateWorkspace(old.id, name, container, icon, theme, savesHistory = history)
        }
        val action = if (old == null) R.string.dejavu_add_workspace else R.string.dejavu_workspace_edit
        val previous = old?.let { "${it.name} → " }.orEmpty()
        val privacy = string(if (history) R.string.dejavu_ai_save_history else R.string.dejavu_workspace_no_history)
        val colors = if (a.has("colors")) " · ${theme?.colors.orEmpty().colorCodes()}" else ""
        return describe(action, "$previous${icon.orEmpty()} $name · ${containerName(container)} · $privacy$colors")
    }

    private fun container(op: String, a: JSONObject): String {
        val old = if (op == "createContainer") null else records.single { it.contextId == a.containerId() }
        if (op == "deleteContainer") {
            val id = requireNotNull(old).contextId
            require(pages.none { it.contextId == id } && state.pins.none { it.containerId == id })
            require(state.workspaces.none { it.containerId == id })
            records.remove(old)
            containers.values.remove(id)
            return describe(R.string.dejavu_ai_delete_container, old.name)
        }
        val name = if (a.has("name")) a.text("name") else requireNotNull(old).name
        val color = if (a.has("color")) {
            ContainerColor.pickable.single { it.key == a.text("color") }
        } else old?.color ?: ContainerColor.BLUE
        val icon = if (a.has("icon")) {
            ContainerState.Icon.entries.single { it.icon == a.text("icon") }
        } else old?.icon ?: ContainerState.Icon.CIRCLE
        val record = BackupContainer(old?.contextId ?: UUID.randomUUID().toString(), name, color, icon)
        if (old == null) {
            records.add(record)
            a.alias(containers, record.contextId)
        } else {
            records[records.indexOf(old)] = record
        }
        val action = if (old == null) R.string.dejavu_container_add else R.string.dejavu_container_edit
        val previous = old?.let { "${it.name} → " }.orEmpty()
        return describe(action, "$previous$name · ${color.key} · ${icon.icon}")
    }

    private fun checkedItems(ids: List<String>): Set<String> {
        val visible = items.values.toSet()
        for (id in ids) {
            pin(id)
            require(state.descendantIds(id).all { it in visible && it !in ids })
        }
        return ids.toSet()
    }

    private fun reorderItems(a: JSONObject): String {
        val anchor = pin(items.getValue(a.text("before")))
        val moving = a.ids("items", items).map(::pin)
        require(moving.isNotEmpty() && anchor !in moving)
        require(moving.all {
            it.workspaceId == anchor.workspaceId && it.parentId == anchor.parentId && it.essential == anchor.essential
        })
        val rest = state.pins - moving.toSet()
        val ordered = rest.toMutableList().apply { addAll(indexOf(anchor), moving) }
        repository.update { it.copy(pins = ordered) to Unit }
        return describe(R.string.dejavu_ai_move_before, moving.joinToString { it.title } + " → ${anchor.title}")
    }

    private fun move(op: String, a: JSONObject): String {
        val space = a.workspace()
        val creating = op == "createFolder"
        val moving = a.ids("tabs", tabs, allowEmpty = creating).map(::page)
        val selectedItems = checkedItems(a.ids("items", items, allowEmpty = creating))
        val pinned = selectedItems + moving.mapNotNull { state.pinOf(it.id)?.id }
        val names = (moving.map(::label) + pinned.map { pin(it).title }).distinct().joinToString()
        val parent = if (a.has("folder")) pin(items.getValue(a.text("folder"))) else null
        require(parent == null || (parent.isFolder && parent.workspaceId == space.id))
        val destination = space.name + (parent?.let { " / ${it.title}" } ?: "")
        val depth = state.folderDepth(parent?.id) + if (creating) 1 else 0
        require(depth <= MAX_FOLDER_DEPTH)
        for (id in pinned) {
            require(parent == null || (parent.id != id && parent.id !in state.descendantIds(id)))
            require(!pin(id).isFolder || depth + state.folderHeight(id) <= MAX_FOLDER_DEPTH)
        }
        val movingIds = moving.map { it.id }.toSet()
        require(creating || movingIds.isNotEmpty() || pinned.isNotEmpty())
        val nested = pinned.flatMap { state.descendantIds(it) }.toSet()
        val affected = movingIds + (pinned + nested).mapNotNull { pin(it).tabId }
        repository.unsplit(state.splits.filter { split ->
            split.tabIds.any { it in affected } && split.tabIds.any { it !in affected }
        }.flatMap { it.tabIds }.toSet())
        repository.moveToWorkspace(movingIds, pinned, space.id)
        val fresh = moving.filter { state.pinOf(it.id) == null }.map { it.source() }
        if (creating) {
            val name = a.text("name")
            val previous = state.pins.map { it.id }.toSet()
            repository.createFolder(space.id, parent?.id, name, pinned, fresh)
            a.alias(items, state.pins.single { it.isFolder && it.id !in previous }.id)
            val contents = if (names.isEmpty()) "" else " ← $names"
            return describe(R.string.dejavu_action_new_folder, "$destination / $name$contents")
        }
        if (parent != null) repository.placePins(space.id, pinned, fresh, PinPlacement.Into(parent.id))
        val action = if (parent == null) R.string.dejavu_action_move_to_workspace else R.string.dejavu_action_move_to_folder
        return describe(action, "$names → $destination")
    }

    private fun item(op: String, a: JSONObject): String {
        if (op == "removeItems") {
            val ids = checkedItems(a.ids("items", items))
            require(ids.isNotEmpty())
            val titles = (ids + ids.flatMap { state.descendantIds(it) }).joinToString { pin(it).title }
            repository.deleteItems(ids)
            return describe(R.string.dejavu_ai_remove_items, titles)
        }
        val item = pin(items.getValue(a.text(if (op == "renameItem") "item" else "folder")))
        if (op == "renameItem") {
            val name = a.text("name")
            if (item.isFolder) repository.renameFolder(item.id, name) else repository.renamePin(item.id, name)
            val action = if (item.isFolder) R.string.dejavu_folder_rename else R.string.dejavu_action_rename_tab
            return describe(action, "${item.title} → $name")
        }
        require(item.isFolder)
        checkedItems(listOf(item.id))
        if (op == "colorFolder") {
            val color = a.text("color")
            require(ContainerColor.pickable.any { it.key == color && it != ContainerColor.VIOLET })
            repository.update { old ->
                old.copy(pins = old.pins.map { if (it.id == item.id) it.copy(color = color) else it }) to Unit
            }
            return describe(R.string.dejavu_ai_folder_color, "${item.title} → $color")
        }
        if (op == "toggleFolder") {
            repository.toggleFolder(item.id)
            return describe(if (item.collapsed) R.string.dejavu_expanded else R.string.dejavu_collapsed, item.title)
        }
        repository.unpackFolder(item.id)
        return describe(R.string.dejavu_folder_unpack, item.title)
    }

    private fun pinnedTab(op: String, a: JSONObject): String {
        val item = pin(items.getValue(a.text("item")))
        require(!item.isFolder)
        val current = item.tabId?.let(::page)
        return when (op) {
            "replacePin" -> {
                requireNotNull(current)
                repository.replacePinUrl(item.id, current.url, current.title)
                describe(R.string.dejavu_action_replace_pin, "${item.title} → ${current.url}")
            }
            "resetPin" -> {
                val url = requireNotNull(item.url)
                require(webHost(url) != null)
                repository.forgetOpenPages(setOf(item.id))
                if (current != null) pages[pages.indexOf(current)] = current.copy(url = url, title = item.title)
                describe(R.string.dejavu_action_reset_pin, "${item.title} → $url")
            }
            else -> {
                require(current == null)
                val url = requireNotNull(item.openUrl ?: item.url)
                require(webHost(url) != null)
                val workspace = item.workspaceId ?: state.activeWorkspaceId
                val id = UUID.randomUUID().toString()
                pages.add(BackupTab(id, url, item.openTitle ?: item.title, item.containerId, workspace, 0, browser.now))
                repository.attachPinned(item.id, id)
                a.alias(tabs, id)
                describe(R.string.dejavu_reopen_closed_tab, "${item.title} · $url")
            }
        }
    }

    private fun setting(a: JSONObject): String {
        val key = a.text("key")
        val prefix = key.substringBefore('.')
        val name = if (prefix == "sort" || prefix == "collapsePins") {
            prefix + "." + spaces.getValue(key.substringAfter('.'))
        } else key
        val raw = a.get("value").toString()
        val allowed = browser.choices[name] ?: when (prefix) {
            "sort", "collapsePins" -> browser.choices.entries.first { it.key.startsWith("$prefix.") }.value
            else -> error("Unknown setting")
        }
        require(allowedOption(name, raw, allowed))
        val value = when (name) {
            "loadingCustomColors" -> parseColors(raw).colorCodes()
            "fullScreenButtonHeight" -> raw.toFloat().toString()
            else -> raw
        }
        val old = settings.put(name, value)
        val label = if (prefix == "sort" || prefix == "collapsePins") {
            val space = state.workspaces.single { it.id == name.substringAfter('.') }
            val title = if (prefix == "sort") R.string.dejavu_sort_tabs else R.string.dejavu_settings_pinned_tabs
            "${space.name} · ${string(title)}"
        } else key.replace('_', ' ').replace(Regex("([a-z])([A-Z])"), "$1 $2")
        return describe(R.string.dejavu_settings, "$label · $old → $value")
    }

    private fun openTab(a: JSONObject): String {
        val url = a.get("url") as String
        require(url.length <= 4096 && url.startsWith("https://") && webHost(url) != null)
        val space = a.workspace()
        val container = if (a.has("container")) a.containerId() else space.containerId
        val id = UUID.randomUUID().toString()
        pages.add(BackupTab(id, url, "", container, space.id, 0, browser.now))
        repository.assignTab(id, space.id)
        a.alias(tabs, id)
        return describe(R.string.dejavu_new_tab, "$url → ${space.name} · ${containerName(container)}")
    }

    private fun BackupTab.source() = PinSource(id, url, title.ifBlank { url }, contextId)

    private fun targets(op: String, a: JSONObject): List<BackupTab> {
        if (op == "closeDuplicates") {
            val workspace = if (a.has("workspace")) a.workspace().id else null
            return pages.filter { workspace == null || workspace == state.workspaceOf(it.id) }
                .groupBy { Triple(state.workspaceOf(it.id), it.contextId, it.url) }.values.flatMap { group ->
                    val keep = group.filter { it.id == selected || state.pinOf(it.id) != null }.ifEmpty {
                        listOf(group.maxBy { maxOf(it.lastAccess, it.createdAt) })
                    }
                    group - keep.toSet()
                }
        }
        if (op == "closeUnused") {
            val days = a.get("days") as Int
            require(days in 1..36500)
            val workspace = if (a.has("workspace")) a.workspace().id else null
            return pages.filter {
                (it.unusedDays(browser.now) ?: -1) >= days && it.id != selected && state.pinOf(it.id) == null &&
                    (workspace == null || state.workspaceOf(it.id) == workspace)
            }
        }
        return if (op == "renameTab" || op == "selectTab" || op == "editTab") {
            listOf(page(tabs.getValue(a.text("tab"))))
        } else {
            a.ids("tabs", tabs).map(::page).also { require(it.isNotEmpty()) }
        }
    }

    private fun tabOperation(op: String, a: JSONObject): String {
        val targets = targets(op, a)
        val ids = targets.map { it.id }.toSet()
        val pinned = ids.mapNotNull { state.pinOf(it)?.id }.toSet()
        val names = targets.joinToString { label(it) }
        val first = targets.firstOrNull()?.id
        when (op) {
            "close", "closeUnused", "closeDuplicates" -> {
                if (targets.isEmpty()) return string(R.string.dejavu_ai_no_matches)
                repository.rememberClosingPages(targets.associate { it.id to (it.url to it.title) })
                pages.removeAll(targets.toSet())
                repository.syncWithTabs((state.assignments.keys + pages.map { it.id }) - ids, true)
                if (selected in ids) selected = null
                return describe(R.string.dejavu_action_close, "(${ids.size}) $names")
            }
            "pin" -> repository.pinTabs(targets.map { it.source() })
            "unpin" -> {
                require(pinned.size == targets.size)
                repository.unpin(pinned)
            }
            "essential" -> {
                repository.addToEssentials(targets.map { it.source() }, pinned, settings["essentialsPerContainer"] == "true")
                require(ids.all { state.pinOf(it)?.essential == true })
            }
            "removeEssential" -> {
                require(targets.all { state.pinOf(it.id)?.essential == true })
                for (tab in targets) {
                    val id = requireNotNull(state.pinOf(tab.id)).id
                    repository.removeFromEssentials(setOf(id), state.workspaceOf(tab.id))
                }
                return describe(R.string.dejavu_action_remove_from_essentials, names)
            }
            "editTab" -> {
                val page = targets.single()
                val url = a.get("url") as String
                require(url.length <= 4096 && url.startsWith("https://") && webHost(url) != null)
                pages[pages.indexOf(page)] = page.copy(url = url, title = "")
                return describe(R.string.dejavu_ai_edit_tab, "$names → $url")
            }
            "renameTab" -> {
                val name = a.text("name")
                if (pinned.isEmpty()) repository.renameTab(ids.single(), name) else repository.renamePin(pinned.single(), name)
                return describe(R.string.dejavu_action_rename_tab, "$names → $name")
            }
            "selectTab" -> {
                selected = ids.single()
                repository.selectWorkspace(state.workspaceOf(ids.single()))
            }
            "duplicate", "changeContainer" -> {
                val changing = op == "changeContainer"
                val container = if (changing) a.containerId() else null
                for (tab in targets) {
                    val id = UUID.randomUUID().toString()
                    val copy = tab.copy(id = id, createdAt = browser.now, lastAccess = 0)
                    if (changing) {
                        pages[pages.indexOf(tab)] = copy.copy(contextId = container)
                        repository.replaceTab(tab.id, id)
                        if (selected == tab.id) selected = id
                        tabs.entries.firstOrNull { it.value == tab.id }?.setValue(id)
                    } else {
                        pages.add(copy)
                        repository.assignTab(id, state.workspaceOf(tab.id))
                    }
                }
                if (changing) {
                    repository.setPinContainer(pinned, container)
                    return describe(R.string.dejavu_action_change_container, "$names → ${containerName(container)}")
                }
            }
            "reorderTabs" -> {
                val anchor = page(tabs.getValue(a.text("before")))
                require(anchor.id !in ids && ids.all { state.workspaceOf(it) == state.workspaceOf(anchor.id) })
                require(state.pinOf(anchor.id) == null && pinned.isEmpty())
                val sort = settings["sort.${state.workspaceOf(anchor.id)}"]
                require(sort == null || sort == "manual")
                pages.removeAll(targets.toSet())
                pages.addAll(pages.indexOf(anchor), targets)
                return describe(R.string.dejavu_ai_move_before, "$names → ${label(anchor)}")
            }
            "split" -> {
                require(ids.size == 2 && ids.map { state.workspaceOf(it) }.distinct().size == 1)
                val orientation = SplitOrientation.fromKey(a.optString("orientation", "top_and_bottom"))
                repository.createSplit(requireNotNull(first), ids.last(), requireNotNull(orientation))
                val action = when (orientation) {
                    SplitOrientation.TOP_AND_BOTTOM -> R.string.dejavu_split_top_and_bottom
                    SplitOrientation.SIDE_BY_SIDE -> R.string.dejavu_split_side_by_side
                }
                return describe(action, names)
            }
            "unsplit" -> repository.unsplit(ids)
            "whatsapp" -> {
                require(draft == null)
                val phone = if (a.has("phone")) a.text("phone") else null
                require(phone == null || RecipientKind.PHONE.isValid(phone))
                draft = WhatsAppDraft(targets.map { it.url to it.title }, phone)
                val recipient = phone ?: string(R.string.dejavu_ai_pick_recipient)
                return describe(R.string.dejavu_ai_draft, "$recipient · " + targets.joinToString { it.url })
            }
            else -> error("Unknown action")
        }
        val action = when (op) {
            "pin" -> R.string.dejavu_action_pin
            "unpin" -> R.string.dejavu_action_unpin
            "essential" -> R.string.dejavu_action_add_to_essentials
            "selectTab" -> R.string.dejavu_ai_select_tab
            "duplicate" -> R.string.dejavu_action_duplicate
            "unsplit" -> R.string.dejavu_action_unsplit
            else -> error("Unknown action")
        }
        return describe(action, names)
    }

    companion object {
        private val fields = mapOf(
            "createWorkspace" to "name as container icon history colors",
            "editWorkspace" to "workspace name container icon history colors",
            "selectWorkspace" to "workspace",
            "deleteWorkspace" to "workspace",
            "reorderWorkspace" to "workspace index",
            "createContainer" to "name as color icon",
            "editContainer" to "container name color icon",
            "deleteContainer" to "container",
            "createFolder" to "name as workspace folder tabs items",
            "move" to "workspace folder tabs items",
            "renameItem" to "item name",
            "toggleFolder" to "folder",
            "unpackFolder" to "folder",
            "colorFolder" to "folder color",
            "removeItems" to "items",
            "reorderItems" to "items before",
            "resetPin" to "item",
            "replacePin" to "item",
            "reopenPin" to "item as",
            "setting" to "key value",
            "open" to "url workspace container as",
            "editTab" to "url tab",
            "closeUnused" to "days workspace",
            "closeDuplicates" to "workspace",
            "close" to "tabs",
            "pin" to "tabs",
            "unpin" to "tabs",
            "essential" to "tabs",
            "removeEssential" to "tabs",
            "renameTab" to "tab name",
            "selectTab" to "tab",
            "duplicate" to "tabs",
            "changeContainer" to "tabs container",
            "reorderTabs" to "tabs before",
            "split" to "tabs orientation",
            "unsplit" to "tabs",
            "whatsapp" to "tabs phone",
        ).mapValues { it.value.split(' ').toSet() }
    }
}
