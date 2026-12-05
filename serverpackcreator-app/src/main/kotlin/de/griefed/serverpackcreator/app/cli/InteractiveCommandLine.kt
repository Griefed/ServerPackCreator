/* Copyright (C) 2026 Griefed
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 *
 * The full license can be found at https:github.com/Griefed/ServerPackCreator/blob/main/LICENSE
 */
package de.griefed.serverpackcreator.app.cli

import de.griefed.serverpackcreator.api.ApiWrapper
import de.griefed.serverpackcreator.api.serverpack.ServerPackGeneration
import de.griefed.serverpackcreator.app.cli.commands.*
import de.griefed.serverpackcreator.app.updater.UpdateChecker
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.jline.builtins.ConfigurationPath
import org.jline.console.CmdLine
import org.jline.console.SystemRegistry
import org.jline.console.impl.Builtins
import org.jline.console.impl.SystemRegistryImpl
import org.jline.keymap.KeyMap
import org.jline.reader.*
import org.jline.reader.impl.DefaultParser
import org.jline.reader.impl.LineReaderImpl
import org.jline.terminal.TerminalBuilder
import org.jline.widget.TailTipWidgets
import org.jline.widget.TailTipWidgets.TipType
import picocli.CommandLine
import picocli.shell.jline3.PicocliCommands
import picocli.shell.jline3.PicocliCommands.ClearScreen
import picocli.shell.jline3.PicocliCommands.PicocliCommandsFactory
import java.io.File
import java.io.PrintWriter
import java.nio.file.Path
import java.util.*
import java.util.function.Supplier

/** The interactive shell: a picocli command tree read from a JLine terminal, for driving SPC without the GUI. */
class InteractiveCommandLine(private val apiWrapper: ApiWrapper, updateChecker: UpdateChecker) {

    private val log by lazy { cachedLoggerOf(this.javaClass) }

    /** The picocli root the subcommands below hang off. */
    val cliCommands = CliCommands(apiWrapper)
    /** Generates a configuration by interviewing the user about a modpack. */
    val configGenCommand = ConfigGenCommand(apiWrapper)
    /** Prints the interactive shell's own help. */
    val helpCommand = HelpCommand()
    /** Runs a generation without the shell, from a configuration file. */
    val runHeadlessCommand = RunHeadlessCommand(apiWrapper)
    /** Re-runs first-time setup (home directory, shipped files). */
    val setupCommand = SetupCommand(apiWrapper)
    /** Checks whether a newer ServerPackCreator has been published. */
    val updateCommand = UpdateCommand(updateChecker)
    /** Reads declared sideness out of a directory of jars. */
    val scanCommand = ScanCommand(apiWrapper)
    /** Assesses a project from platform metadata alone. */
    val clientsideReportCommand = ClientsideReportCommand(apiWrapper)
    /** Assesses a project with a real server boot on top of the metadata. */
    val verifyClientsideCommand = VerifyClientsideCommand(apiWrapper)
    /** Inserts an accepted report's entries into the shipped clientside list. */
    val clientsideApplyCommand = ClientsideApplyCommand()

    @CommandLine.Command(
        name = "",
        description = ["Interactive commandline with completion and autosuggestions."],
        subcommands = [
            ConfigGenCommand::class,
            HelpCommand::class,
            HomeDirCommand::class,
            LanguageCommand::class,
            RunHeadlessCommand::class,
            SetupCommand::class,
            UpdateCommand::class,
            ScanCommand::class,
            ClientsideReportCommand::class,
            VerifyClientsideCommand::class,
            ClientsideApplyCommand::class,
            ClearScreen::class,
            CommandLine.HelpCommand::class
        ]
    )
    /**
     * The picocli root every verb hangs off. A `Runnable` because picocli invokes the top-level command when the
     * user types nothing recognisable, which is where the help goes.
     */
    class CliCommands(private val apiWrapper: ApiWrapper = ApiWrapper.api()) : Runnable {
        private val log by lazy { cachedLoggerOf(this.javaClass) }
        private var reader: LineReaderImpl? = null
        /** Where the commands write. Held so the shell hands them all the same terminal it reads from. */
        var out: PrintWriter? = null

        /** Hand the shared line reader to the commands that prompt, so they read from the same terminal this shell owns. */
        fun setReader(reader: LineReader) {
            this.reader = reader as LineReaderImpl
            out = reader.terminal.writer()
        }

        /** Invoked when no subcommand matched: print the usage rather than doing anything. */
        override fun run() {
            out!!.println(CommandLine(this).usageMessage)
        }

        @CommandLine.Command(
            mixinStandardHelpOptions = true, subcommands = [CommandLine.HelpCommand::class],
            description = [
                "Feeling lucky, Punk? This will generate a server pack config from a passed modpack-directory and generate a server pack in one go. No warranty. No guarantees."
            ]
        )
        /**
         * The one-shot convenience path: derive a configuration from a modpack directory, check it, and generate if it
         * passes — the whole flow a new user is walked through, without the questions.
         *
         * Returns whether a server pack was produced, so a headless run can be turned into an exit code.
         */
        fun feelingLucky(
            @CommandLine.Option(
                names = ["-m", "--modpackDir"],
                description = [
                    "The path to the modpack-directory.",
                    "Windows Users: You can use / instead of \\ in your paths, too."
                ],
                required = true
            ) modpackDir: String?,
            @CommandLine.Option(
                names = ["-d", "--destination"],
                description = [
                    "A destination in which the server pack will be created in.",
                    "All folders, including parent folders, will be created in the process.",
                    "Windows Users: You can use / instead of \\ in your paths, too."
                ],
                required = false
            ) destination: String?
        ): Boolean {
            // Java 25 reads an empty path as the working directory.
            if (!modpackDir.isNullOrEmpty() && File(modpackDir).isDirectory) {
                val modpack = File(modpackDir)
                val packConfig = apiWrapper.configurationHandler.generateConfigFromModpack(modpack)
                packConfig.customDestination = Optional.ofNullable(destination?.let { File(it) })
                val check = apiWrapper.configurationHandler.checkConfiguration(packConfig)
                packConfig.save(File(apiWrapper.apiProperties.configsDirectory, packConfig.name ?: modpack.name), apiWrapper.apiProperties)
                if (!check.allChecksPassed) {
                    println("Encountered the following errors/problems with the config:")
                    for (error in check.encounteredErrors) {
                        println(error)
                    }
                    return false
                } else {
                    val generation = apiWrapper.serverPackHandler.run(packConfig)
                    if (!generation.success) {
                        println("Error generating Server Pack:")
                        for (error in generation.errors) {
                            println(error)
                        }
                        reportScanFindings(generation)
                        return false
                    } else {
                        println("Successfully generated Server Pack: ${generation.serverPack.absolutePath}")
                        reportScanFindings(generation)
                        return true
                    }
                }
            } else {
                log.error("Modpack-directory $modpackDir doesn't exist.")
                return false
            }
        }
    }

    /**
     * Run the interactive shell: build the picocli command tree, then read and dispatch lines until the user quits.
     * The reader's working directory is SPC's home, so a relative path typed at the prompt means what the user expects.
     */
    fun cli(args: Array<String> = arrayOf("")) {
        try {
            val workDir: Supplier<Path> = Supplier { apiWrapper.apiProperties.homeDirectory.absoluteFile.toPath() }
            val builtins = Builtins(workDir, ConfigurationPath(workDir.get(), workDir.get()), null)
            builtins.rename(Builtins.Command.TTOP, "top")
            builtins.alias("zle", "widget")
            builtins.alias("bindkey", "keymap")

            val commands = cliCommands
            val factory = PicocliCommandsFactory()
            val cmd = CommandLine(commands, factory)
            val picocliCommands = PicocliCommands(cmd)
            val parser: Parser = DefaultParser()

            TerminalBuilder.builder().build().use { terminal ->
                val systemRegistry: SystemRegistry = SystemRegistryImpl(parser, terminal, workDir, null)
                systemRegistry.setCommandRegistries(builtins, picocliCommands)
                systemRegistry.register("help", picocliCommands)

                val reader = LineReaderBuilder.builder()
                    .terminal(terminal)
                    .completer(systemRegistry.completer())
                    .parser(parser)
                    .variable(LineReader.LIST_MAX, 50) // max tab completion candidates
                    .build()
                builtins.setLineReader(reader)
                commands.setReader(reader)
                factory.setTerminal(terminal)
                val widgets = TailTipWidgets(
                    reader,
                    { line: CmdLine? -> systemRegistry.commandDescription(line) }, 5, TipType.COMPLETER
                )
                widgets.enable()
                val keyMap = reader.keyMaps["main"]!!
                keyMap.bind(Reference("tailtip-toggle"), KeyMap.alt("s"))

                val prompt = "ServerPackCreator> "
                val rightPrompt: String? = null

                // start the shell and process input until the user quits with Ctrl-D
                var line: String?
                while (true) {
                    try {
                        systemRegistry.cleanUp()
                        line = reader.readLine(prompt, rightPrompt, null as MaskingCallback?, null)
                        systemRegistry.execute(line)
                    } catch (e: UserInterruptException) {
                        // Ignore
                    } catch (e: EndOfFileException) {
                        return
                    } catch (e: Exception) {
                        systemRegistry.trace(e)
                    }
                }
            }
        } catch (t: Throwable) {
            log.error("Error initializing terminal.", t)
        }
    }
}

/**
 * Print what the security scan found, whether or not the generation itself worked.
 *
 * File-level so every command in this file can reach it regardless of nesting. Reported separately
 * from [ServerPackGeneration.errors] because the two are different questions: a pack can build
 * perfectly and still contain an infected mod, and a pack whose files never copied is a failure that
 * has nothing to do with the scan.
 */
private fun reportScanFindings(generation: ServerPackGeneration) {
    if (generation.scanFindings.isEmpty()) {
        return
    }
    println("Security scan findings for this server pack:")
    for (finding in generation.scanFindings) {
        println(finding)
    }
}
