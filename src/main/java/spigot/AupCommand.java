package spigot;

import common.ConfigManager;
import common.HistoryCommandSupport;
import common.ListEntryLoader;
import common.PluginUpdater;
import common.UpdateHistoryLogger;
import common.UpdateOptions;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.FileConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class AupCommand implements CommandExecutor, TabCompleter {

    private final PluginUpdater pluginUpdater;
    private final File listFile;
    private final FileConfiguration config;
    private final Supplier<String> keySupplier;
    private final ConfigManager cfgMgr;
    private final Runnable reloadAction;
    private final Runnable updateAllAction;
    private final Consumer<Runnable> completionDispatcher;
    private final AupGui gui;

    public AupCommand(PluginUpdater pluginUpdater, File listFile, FileConfiguration config, Supplier<String> keySupplier, ConfigManager cfgMgr, Runnable reloadAction, Runnable updateAllAction, Consumer<Runnable> completionDispatcher, AupGui gui) {
        this.pluginUpdater = pluginUpdater;
        this.listFile = listFile;
        this.config = config;
        this.keySupplier = keySupplier;
        this.cfgMgr = cfgMgr;
        this.reloadAction = reloadAction;
        this.updateAllAction = updateAllAction;
        this.completionDispatcher = completionDispatcher;
        this.gui = gui;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("autoupdateplugins.manage")) {
            sender.sendMessage(ChatColor.RED + "You don't have permission to use this command.");
            return true;
        }
        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "download":
            case "update":
                install(sender, Arrays.copyOfRange(args, 1, args.length));
                break;
            case "check":
                check(sender, Arrays.copyOfRange(args, 1, args.length));
                break;
            case "pending":
                showPending(sender);
                break;
            case "log":
                showHistory(sender, Arrays.copyOfRange(args, 1, args.length));
                break;
            case "gui":
                openGui(sender, Arrays.copyOfRange(args, 1, args.length));
                break;
            case "debug":
                toggleDebug(sender, Arrays.copyOfRange(args, 1, args.length));
                break;
            case "add":
                if (args.length >= 3) {
                    addPlugin(sender, args[1], joinArgs(args, 2));
                } else {
                    sender.sendMessage(ChatColor.RED + "Usage: /aup add <identifier> <link>");
                }
                break;
            case "stop":
                stopUpdating(sender);
                break;
            case "reload":
                reloadConfig(sender);
                break;
            case "remove":
                if (args.length >= 2) {
                    removePlugins(sender, args[1]);
                } else {
                    sender.sendMessage(ChatColor.RED + "Usage: /aup remove <identifier|group>");
                }
                break;
            case "list":
                int page = 1;
                if (args.length >= 2) {
                    try {
                        page = Integer.parseInt(args[1]);
                    } catch (NumberFormatException ignore) {
                    }
                }
                listPlugins(sender, page);
                break;
            case "enable":
                if (args.length >= 2) {
                    setEnabled(sender, args[1], true);
                } else {
                    sender.sendMessage(ChatColor.RED + "Usage: /aup enable <identifier|group>");
                }
                break;
            case "disable":
                if (args.length >= 2) {
                    setEnabled(sender, args[1], false);
                } else {
                    sender.sendMessage(ChatColor.RED + "Usage: /aup disable <identifier|group>");
                }
                break;
            default:
                sendHelp(sender);
                break;
        }
        return true;
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(ChatColor.AQUA + "AutoUpdatePlugins Commands:");
        sender.sendMessage(ChatColor.AQUA + "/aup update [plugin|group...]" + ChatColor.GRAY + " - Install specific or all plugins");
        sender.sendMessage(ChatColor.AQUA + "/aup check [plugin|group...]" + ChatColor.GRAY + " - Check for updates without installing");
        sender.sendMessage(ChatColor.AQUA + "/aup pending" + ChatColor.GRAY + " - Show pending manual updates");
        sender.sendMessage(ChatColor.AQUA + "/aup log [today|yesterday|yyyy-MM-dd|page] [page]" + ChatColor.GRAY + " - Show update history");
        sender.sendMessage(ChatColor.AQUA + "/aup gui [page]" + ChatColor.GRAY + " - Open the plugin management GUI");
        sender.sendMessage(ChatColor.AQUA + "/aup stop" + ChatColor.GRAY + " - Stop current updating process");
        sender.sendMessage(ChatColor.AQUA + "/aup reload" + ChatColor.GRAY + " - Reload plugin configuration");
        sender.sendMessage(ChatColor.AQUA + "/aup debug <on|off|toggle|status>" + ChatColor.GRAY + " - Verbose debug logging");
        sender.sendMessage(ChatColor.AQUA + "/aup add <identifier> <link>");
        sender.sendMessage(ChatColor.AQUA + "/aup remove <identifier|group>");
        sender.sendMessage(ChatColor.AQUA + "/aup list [page]");
        sender.sendMessage(ChatColor.AQUA + "/aup enable <identifier|group>");
        sender.sendMessage(ChatColor.AQUA + "/aup disable <identifier|group>");
        sender.sendMessage(ChatColor.GRAY + "Use group:<name> to target a group explicitly.");
    }

    private void openGui(CommandSender sender, String[] args) {
        if (gui == null) {
            sender.sendMessage(ChatColor.RED + "The inventory GUI is unavailable.");
            return;
        }
        int page = 1;
        if (args.length > 1) {
            sender.sendMessage(ChatColor.RED + "Usage: /aup gui [page]");
            return;
        }
        if (args.length == 1) {
            try {
                page = Integer.parseInt(args[0]);
                if (page < 1) {
                    throw new NumberFormatException("page must be positive");
                }
            } catch (NumberFormatException ignored) {
                sender.sendMessage(ChatColor.RED + "Usage: /aup gui [page]");
                return;
            }
        }
        gui.open(sender, page);
    }

    private void stopUpdating(CommandSender sender) {
        boolean stopped = pluginUpdater.stopUpdates();
        if (stopped) sender.sendMessage(ChatColor.YELLOW + "Stop requested. In-flight downloads may complete.");
        else sender.sendMessage(ChatColor.RED + "No update is currently running.");
    }

    private void showHistory(CommandSender sender, String[] args) {
        HistoryCommandSupport.Request request = HistoryCommandSupport.parse(args);
        if (!request.valid) {
            sender.sendMessage(ChatColor.RED + request.error);
            return;
        }
        UpdateHistoryLogger.Page history = pluginUpdater.readHistory(request.day, request.page);
        if (history == null) {
            sender.sendMessage(ChatColor.RED + "Update history is unavailable.");
            return;
        }
        sender.sendMessage(ChatColor.AQUA + "AutoUpdatePlugins log " + history.day
                + ", page " + history.page + "/" + history.totalPages);
        if (history.lines.isEmpty()) {
            sender.sendMessage(ChatColor.YELLOW + "No update history for this date.");
            return;
        }
        for (String line : history.lines) {
            sender.sendMessage(ChatColor.GRAY + HistoryCommandSupport.compactLine(line));
        }
    }

    private void reloadConfig(CommandSender sender) {
        try {
            if (reloadAction != null) reloadAction.run();
        } catch (Throwable ignored) {
        }
        sender.sendMessage(ChatColor.GREEN + "AutoUpdatePlugins configuration reloaded.");
    }

    private void toggleDebug(CommandSender sender, String[] args) {
        boolean current = UpdateOptions.debug;
        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            sender.sendMessage(ChatColor.AQUA + "Debug is currently " + (current ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF"));
            return;
        }
        boolean next = current;
        if ("on".equalsIgnoreCase(args[0])) next = true;
        else if ("off".equalsIgnoreCase(args[0])) next = false;
        else if ("toggle".equalsIgnoreCase(args[0])) next = !current;
        else {
            sender.sendMessage(ChatColor.RED + "Usage: /aup debug <on|off|toggle|status>");
            return;
        }
        UpdateOptions.debug = next;
        try {
            cfgMgr.setOption("behavior.debug", next);
        } catch (Throwable ignored) {
        }
        sender.sendMessage(ChatColor.AQUA + "Debug is now " + (next ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF"));
    }

    private void install(CommandSender sender, String[] selectors) {
        if (pluginUpdater.isUpdating()) {
            sender.sendMessage(ChatColor.RED + "An update is already in progress. Please wait.");
            return;
        }
        if (selectors.length == 0) {
            if (updateAllAction != null) {
                updateAllAction.run();
            } else {
                pluginUpdater.updateList(listFile, serverPlatform(), keySupplier.get());
            }
            sender.sendMessage(ChatColor.GREEN + "Installing all plugin updates...");
            return;
        }

        Map<String, PluginEntry> resolved = resolveEntries(sender, selectors);
        if (!resolved.isEmpty()) {
            pluginUpdater.updateEntries(toLinkMap(resolved), serverPlatform(), keySupplier.get());
            sender.sendMessage(ChatColor.GREEN + "Installing updates for " + resolved.size() + " plugin(s)...");
        }
    }

    private void check(CommandSender sender, String[] selectors) {
        if (pluginUpdater.isUpdating()) {
            sender.sendMessage(ChatColor.RED + "An update is already in progress. Please wait.");
            return;
        }
        Map<String, String> targets;
        if (selectors.length == 0) {
            targets = ListEntryLoader.loadEnabledLinks(listFile);
            pluginUpdater.retainPendingUpdates(targets.keySet());
        } else {
            Map<String, PluginEntry> resolved = resolveEntries(sender, selectors);
            targets = toLinkMap(resolved);
        }
        if (targets.isEmpty()) {
            sender.sendMessage(ChatColor.YELLOW + "No plugins matched.");
            return;
        }
        pluginUpdater.checkEntries(targets, serverPlatform(), keySupplier.get(), summary ->
                dispatch(() -> sendCheckSummary(sender, summary)));
        sender.sendMessage(ChatColor.AQUA + "Update check started for " + targets.size() + " plugin(s).");
    }

    private void showPending(CommandSender sender) {
        pluginUpdater.retainPendingUpdates(ListEntryLoader.loadEnabledLinks(listFile).keySet());
        Map<String, PluginUpdater.PendingUpdate> pending = pluginUpdater.getPendingUpdates();
        if (pending.isEmpty()) {
            sender.sendMessage(ChatColor.YELLOW + "No pending updates.");
            return;
        }
        sender.sendMessage(ChatColor.AQUA + "Pending updates (" + pending.size() + "):");
        for (PluginUpdater.PendingUpdate update : pending.values()) {
            String details = update.versionAndProvider();
            sender.sendMessage(ChatColor.YELLOW + update.pluginName
                    + (details.isEmpty() ? "" : ChatColor.GRAY + " (" + details + ")")
                    + ChatColor.GRAY + (update.requiresManualAction()
                    ? " -> manual download required" : " -> /aup update " + update.pluginName));
            if (update.requiresManualAction()) {
                sender.sendMessage(ChatColor.GRAY + "  " + update.manualReason);
                sender.sendMessage(ChatColor.AQUA + "  " + update.actionUrl);
            }
            if (update.changelogPreview() != null) {
                sender.sendMessage(ChatColor.DARK_GRAY + "  Changelog: " + ChatColor.GRAY + update.changelogPreview());
            }
        }
    }

    private void addPlugin(CommandSender sender, String name, String link) {
        try {
            String error = ListEntryLoader.addEntry(listFile, name, link);
            if (error != null) {
                sender.sendMessage(ChatColor.RED + error);
                return;
            }
            sender.sendMessage(ChatColor.GREEN + "Added " + name);
        } catch (IOException e) {
            sender.sendMessage(ChatColor.RED + "Failed to add plugin: " + e.getMessage());
        }
    }

    private void removePlugins(CommandSender sender, String selector) {
        Map<String, PluginEntry> resolved = resolveEntries(sender, new String[]{selector});
        if (resolved.isEmpty()) {
            return;
        }
        Set<String> names = new LinkedHashSet<>(resolved.keySet());
        try {
            List<String> lines = Files.readAllLines(listFile.toPath(), StandardCharsets.UTF_8);
            boolean changed = false;
            for (Iterator<String> it = lines.iterator(); it.hasNext(); ) {
                String line = it.next();
                for (String name : names) {
                    if (name.equals(ListEntryLoader.entryName(line))) {
                        it.remove();
                        changed = true;
                        break;
                    }
                }
            }
            Files.write(listFile.toPath(), lines, StandardCharsets.UTF_8);
            if (changed) {
                pluginUpdater.clearPendingUpdates(names);
                sender.sendMessage(ChatColor.GREEN + "Removed " + names.size() + " plugin(s).");
            } else {
                sender.sendMessage(ChatColor.RED + "Nothing matched in list.yml");
            }
        } catch (IOException e) {
            sender.sendMessage(ChatColor.RED + "Failed to remove plugin: " + e.getMessage());
        }
    }

    private void listPlugins(CommandSender sender, int page) {
        List<PluginEntry> entries = new ArrayList<>(loadEntries().values());
        if (entries.isEmpty()) {
            sender.sendMessage(ChatColor.YELLOW + "list.yml is empty.");
            return;
        }
        int perPage = 8;
        int pages = Math.max(1, (int) Math.ceil(entries.size() / (double) perPage));
        if (page < 1) page = 1;
        if (page > pages) page = pages;
        int start = (page - 1) * perPage;
        int end = Math.min(start + perPage, entries.size());
        sender.sendMessage(ChatColor.AQUA + "Plugins (page " + page + "/" + pages + "):");
        for (int i = start; i < end; i++) {
            PluginEntry entry = entries.get(i);
            String color = entry.enabled ? ChatColor.GREEN.toString() : ChatColor.RED.toString();
            String label = entry.group != null && !entry.group.isEmpty()
                    ? "[" + entry.group + "] " + entry.name
                    : entry.name;
            sender.sendMessage(color + label + ChatColor.GRAY + " -> " + entry.link);
        }
    }

    private void setEnabled(CommandSender sender, String selector, boolean enable) {
        Map<String, PluginEntry> resolved = resolveEntries(sender, new String[]{selector});
        if (resolved.isEmpty()) {
            return;
        }
        Set<String> names = new LinkedHashSet<>(resolved.keySet());
        try {
            List<String> lines = Files.readAllLines(listFile.toPath(), StandardCharsets.UTF_8);
            boolean changed = false;
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                boolean commented = line.trim().startsWith("#");
                for (String name : names) {
                    if (name.equals(ListEntryLoader.entryName(line))) {
                        if (enable && commented) {
                            lines.set(i, ListEntryLoader.uncommentLine(line));
                            changed = true;
                        } else if (!enable && !commented) {
                            lines.set(i, ListEntryLoader.commentLine(line));
                            changed = true;
                        }
                        break;
                    }
                }
            }
            Files.write(listFile.toPath(), lines, StandardCharsets.UTF_8);
            if (!enable) {
                pluginUpdater.clearPendingUpdates(names);
            }
            if (changed) {
                sender.sendMessage(ChatColor.GREEN + (enable ? "Enabled " : "Disabled ") + names.size() + " plugin(s).");
            } else {
                sender.sendMessage(ChatColor.YELLOW + "No changes were needed.");
            }
        } catch (IOException e) {
            sender.sendMessage(ChatColor.RED + "Failed to modify plugin: " + e.getMessage());
        }
    }

    private Map<String, PluginEntry> resolveEntries(CommandSender sender, String[] selectors) {
        ListEntryLoader.LoadedList loadedList = ListEntryLoader.loadList(listFile);
        Map<String, PluginEntry> entries = toPluginEntries(loadedList);
        LinkedHashMap<String, PluginEntry> resolved = new LinkedHashMap<>();
        for (String selector : selectors) {
            if (!addSelectorMatches(resolved, loadedList, entries, selector)) {
                sender.sendMessage(ChatColor.RED + "Target " + selector + " not found in list.yml");
            }
        }
        return resolved;
    }

    private boolean addSelectorMatches(Map<String, PluginEntry> resolved, ListEntryLoader.LoadedList loadedList, Map<String, PluginEntry> entries, String selector) {
        if (selector == null || selector.trim().isEmpty()) {
            return false;
        }
        PluginEntry direct = findEntry(entries, selector);
        if (direct != null) {
            resolved.put(direct.name, direct);
            return true;
        }

        String explicitGroup = null;
        if (selector.regionMatches(true, 0, "group:", 0, "group:".length())) {
            explicitGroup = selector.substring("group:".length()).trim();
        } else if (findGroup(loadedList, selector) != null) {
            explicitGroup = selector.trim();
        }

        if (explicitGroup == null || explicitGroup.isEmpty()) {
            return false;
        }

        ListEntryLoader.LoadedGroup group = findGroup(loadedList, explicitGroup);
        if (group == null) {
            return false;
        }
        for (String memberName : group.memberNames) {
            PluginEntry entry = entries.get(memberName);
            if (entry != null) {
                resolved.put(entry.name, entry);
            }
        }
        return true;
    }

    private Map<String, PluginEntry> loadEntries() {
        return toPluginEntries(ListEntryLoader.loadList(listFile));
    }

    private Map<String, String> toLinkMap(Map<String, PluginEntry> entries) {
        LinkedHashMap<String, String> links = new LinkedHashMap<>();
        for (PluginEntry entry : entries.values()) {
            links.put(entry.name, entry.link);
        }
        return links;
    }

    private Map<String, PluginEntry> toPluginEntries(ListEntryLoader.LoadedList loadedList) {
        Map<String, PluginEntry> map = new LinkedHashMap<>();
        for (ListEntryLoader.LoadedEntry entry : loadedList.entries.values()) {
            map.put(entry.name, new PluginEntry(entry.name, entry.link, entry.enabled, entry.group));
        }
        return map;
    }

    private PluginEntry findEntry(Map<String, PluginEntry> entries, String name) {
        PluginEntry direct = entries.get(name);
        if (direct != null) {
            return direct;
        }
        for (PluginEntry entry : entries.values()) {
            if (entry.name.equalsIgnoreCase(name)) {
                return entry;
            }
        }
        return null;
    }

    private ListEntryLoader.LoadedGroup findGroup(ListEntryLoader.LoadedList loadedList, String name) {
        ListEntryLoader.LoadedGroup direct = loadedList.groups.get(name);
        if (direct != null) {
            return direct;
        }
        for (ListEntryLoader.LoadedGroup group : loadedList.groups.values()) {
            if (group.name.equalsIgnoreCase(name)) {
                return group;
            }
        }
        return null;
    }

    private List<String> selectorSuggestions(String current, ListEntryLoader.SuggestionMode mode) {
        return ListEntryLoader.selectorSuggestions(listFile, current, mode);
    }

    private String joinArgs(String[] args, int start) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < args.length; i++) {
            if (i > start) sb.append(' ');
            sb.append(args[i]);
        }
        return sb.toString();
    }

    private void dispatch(Runnable action) {
        if (action == null) {
            return;
        }
        if (completionDispatcher != null) {
            completionDispatcher.accept(action);
        } else {
            action.run();
        }
    }

    private void sendCheckSummary(CommandSender sender, PluginUpdater.RunSummary summary) {
        if (summary == null) {
            sender.sendMessage(ChatColor.RED + "Check finished without a summary.");
            return;
        }
        if (summary.available == 0 && summary.failed == 0) {
            sender.sendMessage(ChatColor.GREEN + "Check complete: no updates found for " + summary.total + " plugin(s).");
            return;
        }
        sender.sendMessage(ChatColor.AQUA + "Check complete: " + summary.available + " available, " + summary.unchanged + " unchanged, " + summary.failed + " failed.");
        if (summary.available > 0) {
            sender.sendMessage(ChatColor.YELLOW + "Available: " + summarizeNames(summary.namesFor(PluginUpdater.EntryResult.AVAILABLE)));
            sender.sendMessage(ChatColor.GRAY + "Run /aup pending or /aup update <name|group>.");
        }
        if (summary.failed > 0) {
            sender.sendMessage(ChatColor.RED + "Failed: " + summarizeNames(summary.namesFor(PluginUpdater.EntryResult.FAILED)));
        }
    }

    private String summarizeNames(List<String> names) {
        if (names == null || names.isEmpty()) {
            return "none";
        }
        int limit = Math.min(5, names.size());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append(", ");
            sb.append(names.get(i));
        }
        if (names.size() > limit) {
            sb.append(" +").append(names.size() - limit).append(" more");
        }
        return sb.toString();
    }

    private static class PluginEntry {
        final String name;
        final String link;
        final boolean enabled;
        final String group;

        PluginEntry(String name, String link, boolean enabled, String group) {
            this.name = name;
            this.link = link;
            this.enabled = enabled;
            this.group = group;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();
        if (!sender.hasPermission("autoupdateplugins.manage")) {
            return completions;
        }
        String[] subs = {"download", "update", "check", "pending", "log", "gui", "stop", "reload", "add", "remove", "list", "enable", "disable", "debug"};
        if (args.length == 1) {
            String current = args[0].toLowerCase(Locale.ROOT);
            for (String sub : subs) {
                if (sub.startsWith(current)) {
                    completions.add(sub);
                }
            }
            return completions;
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (Arrays.asList("download", "update", "check").contains(sub)) {
                completions.addAll(selectorSuggestions(args[1], ListEntryLoader.SuggestionMode.ENABLED));
            } else if ("disable".equals(sub)) {
                completions.addAll(selectorSuggestions(args[1], ListEntryLoader.SuggestionMode.ENABLED));
            } else if ("enable".equals(sub)) {
                completions.addAll(selectorSuggestions(args[1], ListEntryLoader.SuggestionMode.DISABLED));
            } else if ("remove".equals(sub)) {
                completions.addAll(selectorSuggestions(args[1], ListEntryLoader.SuggestionMode.ALL));
            } else if ("list".equals(sub)) {
                int pages = Math.max(1, (int) Math.ceil(loadEntries().size() / 8.0));
                for (int i = 1; i <= pages; i++) {
                    String page = Integer.toString(i);
                    if (page.startsWith(args[1])) completions.add(page);
                }
            } else if ("gui".equals(sub)) {
                int pages = AupGui.totalPages(loadEntries().size());
                for (int i = 1; i <= pages; i++) {
                    String page = Integer.toString(i);
                    if (page.startsWith(args[1])) completions.add(page);
                }
            } else if ("log".equals(sub)) {
                completions.addAll(HistoryCommandSupport.dateSuggestions(args[1],
                        pluginUpdater.recentHistoryDays(7)));
                HistoryCommandSupport.Request today = HistoryCommandSupport.parse(new String[0]);
                UpdateHistoryLogger.Page todayHistory = pluginUpdater.readHistory(today.day, 1);
                if (todayHistory != null) {
                    for (String page : HistoryCommandSupport.pageSuggestions(args[1], todayHistory.totalPages)) {
                        if (!completions.contains(page)) completions.add(page);
                    }
                }
            }
        } else if (args.length > 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (Arrays.asList("download", "update", "check").contains(sub)) {
                completions.addAll(selectorSuggestions(args[args.length - 1], ListEntryLoader.SuggestionMode.ENABLED));
            } else if ("log".equals(sub) && args.length == 3) {
                HistoryCommandSupport.Request request = HistoryCommandSupport.parse(new String[]{args[1]});
                if (request.valid) {
                    UpdateHistoryLogger.Page history = pluginUpdater.readHistory(request.day, 1);
                    if (history != null) {
                        completions.addAll(HistoryCommandSupport.pageSuggestions(args[2], history.totalPages));
                    }
                }
            }
        }
        return completions;
    }

    private String serverPlatform() {
        if (hasClass("io.papermc.paper.threadedregions.RegionizedServer")
                || containsIgnoreCase(Bukkit.getVersion(), "folia")
                || containsIgnoreCase(Bukkit.getServer().getName(), "folia")) {
            return "folia";
        }

        if (hasClass("org.purpurmc.purpur.PurpurConfig")
                || containsIgnoreCase(Bukkit.getVersion(), "purpur")) return "purpur";

        if (hasClass("io.papermc.paper.configuration.Configuration")
                || hasClass("com.destroystokyo.paper.PaperConfig")
                || containsIgnoreCase(Bukkit.getServer().getName(), "paper")
                || containsIgnoreCase(Bukkit.getVersion(), "paper")) {
            return "paper";
        }

        if (hasClass("org.spigotmc.SpigotConfig")
                || containsIgnoreCase(Bukkit.getServer().getName(), "spigot")
                || containsIgnoreCase(Bukkit.getVersion(), "spigot")) {
            return "spigot";
        }

        return "bukkit";
    }

    private static boolean hasClass(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean containsIgnoreCase(String text, String needle) {
        return text != null && needle != null
                && text.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }
}
