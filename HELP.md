<topic title="Tips, tricks and help" id="help-library" is-library="true">

# Tips, tricks and help

## Custom Themes

As of 5.0.0 you can create your own themes for ServerPackCreator. To get an idea on what a custom theme looks like,
take a look at the different `properties`-files inside the `themes`-directory when using ServerPackCreators GUI.

To see the examples in action, browse to *Settings -> GUI* and select any of the following from the themes-dropdown:

- BisectHosting
- Chorb
- Elocin
- Kreezxil
- ModernGamingWorld

They're people, or in the case of BisectHosting a company, which have had a noticeable impact on ServerPackCreator in a
good way. So as a little "Thank You", I've decided to add custom themes in their name.

The FormDev theme editor was used in the creation of these themes. You can get it here:
https://www.formdev.com/flatlaf/theme-editor/#download

Run the downloaded JAR-file and point it towards the themes-directory. That will allow you to take a proper look at the
custom themes, along with a preview of your changes.

FormDevs documentation for customization is pretty nice. I suggest you take a thorough look at it over at:
https://www.formdev.com/flatlaf/customizing/

Experiment with the existing themes, create your own and have fun!

Every .properties-file in the themes-folder will automatically be added to the list of available themes inside
ServerPackCreator. If you've added or changed a theme whilst running ServerPackCreator, you will need to restart it for
the changes to take effect.

Request for theme creations will be ignored. Please be aware that I implemented this feature so YOU can create themes.
Not in order for ME to create themes FOR you. :D

Happy theming!

## Start Script Templates (3.8.x and up)

Inside the `server_files`-directory you will find the three default templates:

1. `default_template.ps1`
2. `default_template.sh`
3. `default-template.bat`

You have two options now:

1. Edit the existing default templates to your liking and saving them under a different name
2. Create your own templates or add additional ones for different file-endings

### Powershell

> **Windows Updates**
> Sometimes, Windows updates reset the execution policy of PowerShell scripts, which in turn requires
> you, the user, to change it again. Should PowerShell scripts display the behaviour of *Opening and
then immediately closing* again, consult the **Running Powershell scripts**-section again below.
> {.is-warning}


> **Paths with spaces**
> Powershell scripts by default can not be opened with a double-click if the path to said script
> contains spaces. If you wish to remedy this or want to read more about this behaviour, this article
> talks about it in great detail:
[Fix Problem Where Windows PowerShell Cannot Run Script Whose Path Contains Spaces](https://blog.danskingdom.com/fix-problem-where-windows-powershell-cannot-run-script-whose-path-contains-spaces/)<br>
> Keep in mind though that things may still break when working with paths with spaces in them. If
> things still break with a path with spaces, even after trying the fixes from the link above, then I
> suggest moving things to a folder whose path contains no spaces. I'm afraid there's nothing I can do
> about that.
> {.is-warning}

> **Running Powershell scripts**
> By default, running Powershell scripts from untrusted sources is probably disabled on your system.
> As such, you will not be able to run the `start.ps`-scripts just yet. You need to allow running
> unsigned scripts first. See https://superuser.com/a/106363 for a short explanation on how to
> enable/allow running unsigned scripts with Powershell.
> Bear in mind that this introduces a security risk on your system. After making the changes from the
> link above, you can run any Powershell script you like, and as such, introduce any and all security
> risk into your system. So, beware when running scripts from unknown sources. If you run the
> exectuion-policy command from a non-administrator terminal, you may be prompted with a question as
> to how exactly you would like to adjust it. When this happens, please select `[Y]`, as any other option is potentially
> more dangerous.
> {.is-warning}

### Default values

ServerPackCreator always supplies a couple of default key-value-pairs during script creation.
These are stored in a separate file called `variables.txt`.

The following placeholders will be replaced by ServerPackCreator during the creation of the scripts and variables.txt.

| Key                                    | Value                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
|----------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| SPC_SERVERPACKCREATOR_VERSION_SPC      | The version of ServerPackCreator with which the start script was created.                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| SPC_MINECRAFT_VERSION_SPC              | The Minecraft version of the modpack from which the server pack is created.                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| SPC_MODLOADER_SPC                      | The modloader of the modpack from which the server pack is created.                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| SPC_MODLOADER_VERSION_SPC              | The modloader version of the modpack from which the server pack is created.                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| SPC_JAVA_ARGS_SPC                      | Java JVM args which are to be used when running the server pack.                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| SPC_JAVA_SPC                           | `java` by default. Start scripts in ZIP-archives will always receive `java` as the value. You may change the value in the table provided in the GUI if you need a different Java path for local testing and debugging. Scripts in the unzipped server pack will have the custom value avaiable.                                                                                                                                                                                                                 |
| SPC_FABRIC_INSTALLER_VERSION_SPC       | The latest release version of the Fabric installer during creation.                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| SPC_QUILT_INSTALLER_VERSION_SPC        | The latest release version of the Quilt installer during creation.                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| SPC_LEGACYFABRIC_INSTALLER_VERSION_SPC | The latest release version of the LegacyFabric installer during creation.                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| SPC_RECOMMENDED_JAVA_VERSION_SPC       | The recommended Java version to use with the modded server, as stated by Mojang themselves.                                                                                                                                                                                                                                                                                                                                                                                                                     |
| SPC_WAIT_FOR_USER_INPUT_SPC            | true/false allows you to enable/disable user confirmation upon graceful script ending.                                                                                                                                                                                                                                                                                                                                                                                                                          |
| SPC_ADDITIONAL_ARGS_SPC                | Additional arguments to supply to the JVM when starting the server. `-Dlog4j2.formatMsgNoLookups=true` by default.                                                                                                                                                                                                                                                                                                                                                                                              |
| SPC_RESTART_SPC                        | true/false allows you to enable/disable automatically restarting the server should it crash.                                                                                                                                                                                                                                                                                                                                                                                                                    |
| SPC_SKIP_JAVA_CHECK_SPC                | true/false allows you to disable/enable the compatibility check of your Minecraft version and the provided Java version, as well as the automatic installation of a compatible Java version, should JAVA be set to 'java'.                                                                                                                                                                                                                                                                                      |
| SPC_JDK_VENDOR_SPC                     | For the automatic installation of a JDK compatible with the Minecraft version of your server pack. For an extensive list of available vendors, check out https://github.com/Jabba-Team/jabba/blob/c19c6ce2ae9645c39bbdca07b6c4e2ea39155f73/index.json<br>   Note - For the installation to take place:<br>- SKIP_JAVA_CHECK must be set to 'false'<br>- JAVA be set to 'java'<br>- No 'java' command be available OR<br>- The available Java version behind 'java' be incompatible with your Minecraft version. |
| SPC_JABBA_INSTALL_URL_PS_SPC           | The URL to the PowerShell install-script for Jabba.                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| SPC_JABBA_INSTALL_URL_SH_SPC           | The URL to the Shell install-script for Jabba.                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| SPC_JABBA_INSTALL_VERSION_SPC          | The version of Jabba to install.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| SPC_SERVERSTARTERJAR_FORCE_FETCH_SPC   | Whether the ServerStarterJar, when using Forge or NeoForge, should be refreshed at every start. Also affects updates to newer versions.                                                                                                                                                                                                                                                                                                                                                                         |
| SPC_SERVERSTARTERJAR_VERSION_SPC       | The version of the ServerStarterJar to use. Set to 'latest' to always use the latest available version.                                                                                                                                                                                                                                                                                                                                                                                                         |
| SPC_USE_SSJ_SPC                        | true/false allows you to enable/disable the usage of the ServerStarterJar by the NeoForge project when you are using Forge. You should not need to change this: the start script skips the ServerStarterJar by itself wherever it cannot launch Forge (Minecraft 1.20.2 and 1.20.3, and Java 24 and newer) and installs Forge itself instead, saying so on the console. Setting this to false does that for every version, which costs the hosting-company compatibility the ServerStarterJar provides elsewhere.                                                                                                                                                                                                                    |

Jabba is a piece of software which makes the installation and usage of a JDK according to the system you are on very easy.
It is used by the `install_java.xxx`-scripts to supply the correct Java version for your modded server should the criteria
mentioned in the `SPC_SKIP_JAVA_CHECK_SPC` and `SPC_JDK_VENDOR_SPC` be satisfied.

#### variables.txt contents

The contents of the variables are as follows. See `### Default values` above for details, descriptions and explanations.

| Key                            | Value                                                        |
|--------------------------------|--------------------------------------------------------------|
| MINECRAFT_VERSION              | SPC_MINECRAFT_VERSION_SPC                                    |
| MODLOADER                      | SPC_MODLOADER_SPC                                            |
| MODLOADER_VERSION              | SPC_MODLOADER_VERSION_SPC                                    |
| LEGACYFABRIC_INSTALLER_VERSION | SPC_LEGACYFABRIC_INSTALLER_VERSION_SPC                       |
| FABRIC_INSTALLER_VERSION       | SPC_FABRIC_INSTALLER_VERSION_SPC                             |
| QUILT_INSTALLER_VERSION        | SPC_QUILT_INSTALLER_VERSION_SPC                              |
| RECOMMENDED_JAVA_VERSION       | SPC_RECOMMENDED_JAVA_VERSION_SPC                             |
| JAVA_ARGS                      | "SPC_JAVA_ARGS_SPC"                                          |
| JAVA                           | "SPC_JAVA_SPC"                                               |
| WAIT_FOR_USER_INPUT            | SPC_WAIT_FOR_USER_INPUT_SPC                                  |
| ADDITIONAL_ARGS                | SPC_ADDITIONAL_ARGS_SPC                                      |
| RESTART                        | SPC_RESTART_SPC                                              |
| SKIP_JAVA_CHECK                | SPC_SKIP_JAVA_CHECK_SPC                                      |
| JDK_VENDOR                     | SPC_JDK_VENDOR_SPC                                           |
| JABBA_INSTALL_URL              | SPC_JABBA_INSTALL_URL_PS_SPC or SPC_JABBA_INSTALL_URL_SH_SPC |
| JABBA_INSTALL_VERSION          | SPC_JABBA_INSTALL_VERSION_SPC                                |
| JABBA_INSTALL_VERSION          | SPC_JABBA_INSTALL_VERSION_SPC                                |
| SERVERSTARTERJAR_FORCE_FETCH   | SPC_SERVERSTARTERJAR_FORCE_FETCH_SPC                         |
| SERVERSTARTERJAR_VERSION       | SPC_SERVERSTARTERJAR_VERSION_SPC                             |
| USE_SSJ                        | SPC_USE_SSJ_SPC                                              |

Plus any additional custom key-value pair you added to your server pack config.

#### Custom key-value pairs in the variables.txt

In order to add custom key-value pairs to the variables.txt, make sure to pre- and suffix your keys with `CUSTOM_` and
`_CUSTOM`. Every key which matches this criteria gets added to the end of the variables.txt during its creation. 

### Placeholders and values (3.14.x and up)

As of 3.14.x you can add and edit placeholders.
Make sure to map your desired value to the appropriate placeholder key.
The GUI provides a table where you can configure these, or any other values, to your liking.

The way this system works is that ServerPackCreator scans the given template for any occurance of a
given placeholder, say `SPC_JAVA_SPC`, and replaces that occurrence in the template with the assigned
value, `java` by default unless you changed it. (Also `java` for the ZIP-archive, if any is created.)
After every configured placeholder has been replaced with the configured value, the resulting text
is written to the start scripts, based on the file-endings of your provided templates.
BAM! Template engine with customizable content!

> **Working with custom placeholders**
> When adding custom placeholders to your start script templates, make sure to write them in such a
> way that no other text may get replaced with the value by accident.
> Take the default placeholders for example. They have a pre- and suffix, `SPC_` and `_SPC`
> respectively. That way, no other text will get replaced by accident. If you
> were to use placeholders such as `JAVA` only, then bad stuff can and will happen. The default
> shell-script, for example, uses the variable name `JAVA` for Java-based operations. With the
> previously mentioned placeholder `JAVA`, that variable would be removed from the scripts,
> potentially rendering them useless. Nobody wants that, right? :D
> {.is-warning}


> **Default placeholder limitations**
> Of all available default placeholders mentioned above, only one of them can be overridden via a given configuration.
> Said placeholder is `SPC_JAVA_SPC`. This one allows you to set a different Java executable/binary path for your local scripts,
> to make testing your server pack easier. The files in the ZIP-archive will always have the `SPC_JAVA_SPC=java` key-value-pair,
> to ensure any given user of your server pack has the value most likely to work on their system.
> {.is-warning}

### Java Install Templates

Starting from version 6.0.0, ServerPackCreator will install the required Java version for the modded Minecraft server
using a set of install-scripts. These are based on templates, just like the start scripts.

In the `server_files`-directory, you will find a couple of files which follow the naming convention of `default_java_template.xxx`
where `xxx` represents the type of the script, e.g. bat, ps1 or sh.

Changing these templates follows the same procedure as the start scripts. The properties are as follows:

```properties
de.griefed.serverpackcreator.serverpack.java.template.bat=...
de.griefed.serverpackcreator.serverpack.java.template.ps1=...
de.griefed.serverpackcreator.serverpack.java.template.sh=...
```

You may also use the GUI, Settings -> Global -> Java Script Templates -> Reset to default values, to reset the
entirety of the template setting to factory defaults.

> **Attention when writing PowerShell Install Templates**
> When writing a PowerShell Java Installation Template make sure that everything is wrapped in a function called
> 
> RunJavaInstallation
> 
> The Install-template gets sourced in the start-script and the function called from inside the start script. Unless you
> know a better way of handling this, this is the way it's gotta be, unfortunately.
> {.is-warning}

### Changing the default templates

Starting from versions **3.13.x** and up, the default templates are always overwritten during
startup of ServerPackCreator, to ensure any user always has the latest version of the default
templates available to them and to ensure any changes made to them, by me, end up in the users
hands.
This has the benefit of making any migration for future versions not your problem.

The downside: If you want to customize these templates, you will have to create separate templates
and set the property for the templates accordingly.

In other words:

1. Copy the desired template to a name of your liking, e.g. `custom-template.sh`
2. Make your changes to these custom templates
3. Set `de.griefed.serverpackcreator.serverpack.script.template.sh` to `/path/to/custom/templates/custom-template.sh`
4. ...
5. Profit

Repeat the same for `ps1` or `bat` if you so desire. Keep in mind to change the properties accordingly.
The last section of the property-key determines the type of the script, see the following for an example:

```properties
de.griefed.serverpackcreator.serverpack.script.template.bat=...
de.griefed.serverpackcreator.serverpack.script.template.ps1=...
de.griefed.serverpackcreator.serverpack.script.template.sh=...
```

Each of these represents the path to a template, for bat, ps1 and sh respectively. If you wish to add a template for
another type, simply add a property which ends with your desired type, like so

`de.griefed.serverpackcreator.serverpack.script.template.zsh=...`

> **Encoding**
> When writing custom templates, you must store them with **UTF-8** encoding. That is the encoding in
> which ServerPackCreator reads them. So in order for control characters or any other special
> characters to work as you expect them to, make sure to encode your custom templates in **UTF-8**!
> {.is-warning}


### Removing templates

If you wish to return back to the default template for any of the types supported by default (bat, ps1, sh),
simply remove the property from the `serverpackcreator.properties` and restart ServerPackCreator.

You may also use the GUI, Settings -> Global -> Script Templates -> Reset to default values, to reset the
entirety of the template setting to factory defaults.

## Automatically updating script Java placeholder (3.14.x and up)

As of ServerPackCreator version 3.14.x you can define properties which, when configured correctly,
will set the `SPC_JAVA_SPC`-placeholder in the script variables depending on which Java version is
required by Minecraft. This makes testing your server pack on your system much easier, as you no longer need
to edit the `variables.txt` after you generated your server pack.

The property in question:

- `de.griefed.serverpackcreator.script.javaN`

Where `N` represents the version of the Java installation you want to make available to
ServerPackCreator for script placeholder editing.
Set any of these to the exact path to your correlating Java executable or binary file.

Examples:

- `de.griefed.serverpackcreator.script.java8=C\:/Program Files/Java/jdk1.8.0_331/bin/java.exe`
- `de.griefed.serverpackcreator.script.java17=C\:/Program Files/Java/jdk-17.0.3.1/bin/java.exe`

Now, when you select your Minecraft version in your GUI, or load an already existing configuration,
ServerPackCreator will set the value for the `SPC_JAVA_SPC`-placeholder to either
`C\:/Program Files/Java/jdk1.8.0_331/bin/java.exe` or
`C\:/Program Files/Java/jdk-17.0.3.1/bin/java.exe`,
depending on whether the Minecraft version requires Java 8 or Java 17.

The `SPC_JAVA_SPC`-placeholder in the scripts in the ZIP-archives, should you choose to let
ServerPackCreator create one, will still be set to `java`. This is to ensure that anyone who downloads or uses your
server pack will use their own Java version, or has the required Java version installed by the start-scripts.
It is discouraged to create a ZIP-file yourself, as a manually created ZIP-file may contain files disallowed on
CurseForge/Modrinth/etc..

### Deactivating the automatic updating of the Java placeholder

It may not be desired by everyone to always automatically update the Java placeholder in the script
variables.
If you don't want ServerPackCreator to do so, set the following property in
your `serverpackcreator.properties` to `false`

`de.griefed.serverpackcreator.script.java.autoupdate`

This will disable the automatic updating of the `SPC_JAVA_SPC`-placeholder in your script variables.

## Clientside-only modslist

### Updating

If you wish to use the latest and greatest hits of clientside-only mods ServerPackCreator has to
offer, you need to update it via **Menu Bar -> Edit -> Update Fallback Clientside Modslist** and
then either

- In the GUI, head to the **Advanced Section** of your server pack config, to the clientside- and whitelist, and click the reset-button (cog with two red arrows) 

**OR**

- Clear your clientside-only mods list in your config, save it, then load it again (either via the menu or by restarting SPC)

**OR**

- Generate a new configuration and migrate your old config to it

**OR**

- Generate a new configuration and copy the list to your old config manually

**OR**

- Empty the clientside-mods field, save the configuration, load the configuration. This will fill it with the default clientside-mods list

If you added custom mods to this list, you must make sure you migrate them over to the new setting
yourself.

### Filter methods (3.12.x and up)

You can change the behaviour with which ServerPackCreator filters the mods with the list of
clientside-only modslist you specify.
By default, ServerPackCreator will check each entry in that list against the name of every mod-JAR
in your modpacks mods-directory and see whether said JAR starts with said entry.

Example:

- JAR: BetterPingDisplay-1.16.5-1.0.jar
- Entry: BetterPingDisplay-

The mod will be excluded, because its name starts with `BetterPingDisplay-`.

This behaviour can be changed by
editing `de.griefed.serverpackcreator.serverpack.autodiscovery.filter=START`
in `serverpackcreator.properties`.

There are five possible settings which affect the way these filters happen:

1. **`START`**

    - Default setting. Checks whether the name of a mod *starts* with a given entry.

2. **`END`**

    - Checks whether the name of a mod *ends* with a given entry.

3. **`CONTAIN`**

    - Checks whether the name of a mod *contains* a given entry.

4. **`REGEX`**

    - Performs a regex-match of the name of a mod against a given entry.

5. **`EITHER`**

    - Not recommended unless you know **exactly** what you are doing. If used carelessly, this can
      result in all mods or unwanted mods being excluded. Checks whether any of the above result in
      a positive match.

### Automatic detection of clientside-only mods

ServerPackCreator can try and automatically determine whether a mod is clientside-only or not. This
feature is enabled by default. In order to deactive/activate it manually,
set `de.griefed.serverpackcreator.serverpack.autodiscoverenabled` to `true` (enable) or `false` (
disable).

Keep in mind: This feature is not 100% foolproof. It can not and will not detect every
clientside-only mod due to the diverse nature of Minecraft mods and the way their creators declare
sideness or dependencies.

If you encounter a mod that did not get caught by the autodetection and is not yet present in the
fallback-list, please create
an [improvement request on GitHub](https://github.com/Griefed/ServerPackCreator/issues/new?assignees=Griefed&labels=enhancement&template=improvement.yml&title=%5BImprovement+request%5D%3A+)
with the title being similar to

> [Improvement request]: Add mod-x, mod-y and mod-z to the fallback-list

In the **What's the feature you would like to be improved?**-section, something along the lines of

> I would like the following mods to be added to the fallback-modslist
> - mod-x (Link to CurseForge project)
> - mod-y (Link to CurseForge project)
> - mod-z (Link to CurseForge project)

## FancyMenu

Starting from version **2.12.1** FancyMenu can be run on servers, too.
If you use **2.12.1** or newer, and you want to include it in your server pack, you need to:

1. Remove the `fancymenu_`-entry from your list of clientside-only mods-list.
2. To be on the safe side, add an entry to your file/directories to include in your server pack for
   your version of FancyMenu:
    - Example: `mods/fancymenu_forge_2.12.1_MC_1.19-1.19.1.jar;mods/fancymenu_forge_2.12.1_MC_1.19-1.19.1.jar`

## JVM flags/args

Say you've got a couple of extra flags or arguments you want your server to start wich. Maybe
allocate more RAM? Use Aikars flags?

Right next to the Java Args textarea is a button which will set your args
to [Aikars Flags](https://aikar.co/mcflags.html). If you've already entered something into said
textarea, ServerPackCreator will ask you whether you want to overwrite the current settings,
replacing them with Aikars flags.

Using said button will set the textarea to:

> -Xms4G -Xmx4G -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 -XX:
> +UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:+AlwaysPreTouch -XX:G1NewSizePercent=30 -XX:
> G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M -XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5 -XX:
> G1MixedGCCountTarget=4 -XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90
> -XX:G1RSetUpdatingPauseTimePercent=5 -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem -XX:
> MaxTenuringThreshold=1 -Dusing.aikars.flags=https://mcflags.emc.gs -Daikars.new.flags=true

These will be saved to the start scripts which ServerPackCreator will create during the server pack
generation.

If you wish to change these flags globally, you will need to edit
your `serverpackcreator.properties`-file and
change `de.griefed.serverpackcreator.configuration.aikar` to your liking.

**Note:** This is not a pack-by-pack configuration, but global. Meaning: Changing this setting and
using the appropriate button in the GUI will result in the same setting for all server pack
configurations.

## Excluding files

### Using exclusion-filters

You can specify exclusion-filters for every inclusion-specification of your server pack config.
There are two ways of telling SPC to exclude files.

1. Inclusion-specific exclusion

This will exclude files only for the inclusion at hand. So if you specify an exclusion for, say, *config*, then only
files from *config* will be excluded.

Setting `config.brandon3055.servers.1234-5678-91011-121314.dat` as the exclusion-filter for *config* will
exclude said file from the config-directory during server pack generation.

2. Global exclusion

If you specify an exclusion-filter for an inclusion-spec *without setting a source*, then it will be treated as a global
exclusion-filter, which can and will affect every single inclusion-spec in your server pack.

Setting `.*.png`, for example, will exclude every *.png*-file from your server pack.

### From ZIP-archives

You can globally configure files which should be excluded from ZIP-archives.
To do so, you need to edit your `serverpackcreator.properties`-file and change
the `de.griefed.serverpackcreator.serverpack.zip.exclude`-property to your liking.

There are some filters you can make use of if you want to, for example, exclude a files which has
the Minecraft version, modloader name, or modloader version in its name.

These filters are to be used in plain text, meaning:

1. `MINECRAFT_VERSION`
2. `MODLOADER`
3. `MODLOADER_VERSION`

If any file you specify contains any of these three strings, they will be replaced respectively.
Example:
`minecraft_server.MINECRAFT_VERSION.jar` becomes `minecraft_server.1.16.5.jar` when generating a
server pack for a modpack which uses Minecraft version 1.16.5.

The default setting
is `minecraft_server.MINECRAFT_VERSION.jar,server.jar,libraries/net/minecraft/server/MINECRAFT_VERSION/server-MINECRAFT_VERSION.jar`
and will exclude the Minecraft server jar, a file called `server.jar`, as well as the Minecraft
server jar should it be present in the `libraries`-folder.

To deactivate the exclusion alltogether,
set `de.griefed.serverpackcreator.serverpack.zip.exclude.enabled` to `false`

## Minecraft's snapshots and pre-releases (3.12.x and up)

If your modloader supports Minecraft snapshots or pre-releases, you can use those, too.

Simply set `de.griefed.serverpackcreator.minecraft.snapshots` in your `serverpackcreator.properties`
to `true`

Then, when using the GUI, you will be able to select any weekly release, snapshot, pre-release and
more, just like that.

## Modes

ServerPackCreator has three main modes in which it can operate or in which you can use it.

- CLI (Commandline Interface)
- GUI (Graphical User Interface)
- Webservice (Provide a webservice through which to generate server packs)

There are a couple more ways to use/run ServerPackCreator which may or may not be helpful for you,
depending on how you plan on using it:

```
-lang:
    Allows you to use one of the available languages for ServerPackCreator. I can not
    guarantee that each of the following available languages is 100% translated.
    You best choice is en_us, or not specifying any as that is the default, because
    I write ServerPackCreator with english in mind.

-cgen:
    Generates a basic server pack configuration from the specified modpack.
    Examples:
        -cgen "/path/to/modpack"
        -cgen "C:/users/<YOUR_USER>/CurseForge/instances/modpack"

-update:
    Check whether a new version of ServerPackCreator is available for download.
    If an update is available, the version and link to the release of said update are
    written to the console so you can from work with it from there.
    Note: When you installed ServerPackCreator using the official installers, this will try and attempt
    updating your current installation if an update is available.

-cli:
    Run ServerPackCreator in an interactive commandline-mode.
           
-withallinconfigdir:
    Runs generations for all configurations present in ServerPackCreator's configs-directory.

-config:
    Generate a server pack from a specific server pack configuration from the commandline.
    Examples:
        -config "/path/to/serverpack.conf"
        -config "C:/users/<YOUR_USER>/serverpack.conf"

-feelinglucky:
    Feeling lucky, Punk? This will generate a server pack config from a passed modpack-directory and generate
    a server pack in one go. No warranty. No guarantees.
    Examples:
        -feelinglucky "/path/to/modpack"
        -feelinglucky "C:/users/<YOUR_USER>/CurseForge/instances/modpack"

--destination:
    Only effective in combination with -config or -feelinglucky. Sets the destination in which the server pack
    will be generated in.
    Examples:
        -config "/path/to/serverpack.conf" --destination "/path/to/desired/location"
        -config "C:/users/<YOUR_USER>/serverpack.conf" --destination "C:/users/<YOUR_USER>/serverpack"
        -feelinglucky "/path/to/modpack" --destination "/path/to/desired/location"
        -feelinglucky "C:/users/<YOUR_USER>/CurseForge/instances/modpack" --destination "C:/users/<YOUR_USER>/serverpack"

-web:
    Run ServerPackCreator as a webservice available at http://localhost:8080. The webservice
    provides the same functionality as running ServerPackCreator in GUI mode (so no Commandline
    arguments and a non-headless environment) as well as a REST API which can be used in different ways.
    For more information about the REST API, please see the Java documentation:
        - GitHub Pages: https://griefed.github.io/ServerPackCreator/
        - GitLab Pages: https://griefed.pages.griefed.de/ServerPackCreator/

-gui:
    Run ServerPackCreator using the graphical user interface. If your environment supports
    graphics, i.e. is not headless, then this is the default mode in which ServerPackCreator
    started as when no arguments are used.

--setup:
    Set up and prepare the environment for subsequent runs of ServerPackCreator.
    This will create/copy all files needed for ServerPackCreator to function
    properly from inside its JAR-file and setup everything else, too. You can pass a properties-file, too
    if you so desire.
    Examples:
        --setup "/path/to/custom.properties"
        --setup "C:\path\to\custom.properties"

--home:
    Override the home-directory setting for your user. Can be used in combination with other arguments.
    Examples:
        --home "/path/to/directory"
        --home "C:\users\<YOUR_USER>\SPC"
```

Each of these modes has its advantages and disadvantages.

### CLI:

| Advantages                                                                                                                                  | Disadvantages                                                                                                         |
|:--------------------------------------------------------------------------------------------------------------------------------------------|:----------------------------------------------------------------------------------------------------------------------|
| No need for a graphical environment. Can be used on a server to generate a server pack for immediate use.                                   | Gathering of information for a configuration file is tedious.                                                         |
| Step-by-Step generation of a configuration-file with the use of the `-cgen` argument. Generated config will be used immediately afterwards. | No convenience features file folder-browsing or jumping to the generated server pack after generation.                |
| Automate using `-config`, and optionally `--destination`, in order to create a server pack from a specific config, in a specific location.  | Debugging in case of a broken/erroring configuration file can be time consuming. Careful reading of logs is required. |
|                                                                                                                                             | Manual editing of the configuration-file in case you want to change it.                                               |

### GUI:

| Advantages                                                                                                             | Disadvantages                     |
|:-----------------------------------------------------------------------------------------------------------------------|:----------------------------------|
| Browse the filesystem for folders and file required by the configuration.                                              | Requires a graphical environment. |
| Setting up a configuration by browsing the filesystem and selecting your Minecraft and modloader versions from a list. |                                   |
| Browsing the generated server pack after generation has finished.                                                      |                                   |
| Loading and saving different configurations for quick generation of multiple server packs in short succession.         |                                   |
| Edit the configuration in the GUI. No manual file-editing required.                                                    |                                   |

### Webservice:

| Advantages                                                                                                                                           | Disadvantages                                             |
|:-----------------------------------------------------------------------------------------------------------------------------------------------------|:----------------------------------------------------------|
| No installation/setup required if a public instance is available somewhere.                                                                          | Requires someone to setup a publicly accessible instance. |
| Voting system to let users indicate whether a generated server pack works.                                                                           | Requires somewhat modern browser versions.                |
| Open REST API. Interaction with the webservice does not *require* a browser. You can request a server pack generation and/or download from the CLI.  | Not all browers may be supported.                         |

## Plugins

ServerPackCreator gives you the ability to use plugins, which can enhance your experience in a
limited amount of ways.

Any given plugin has the chance to do various things:

- Before a server pack is generated
- After a server pack was generated, but BEFORE the ZIP-archive is created
- After a server pack and its ZIP-archive were generated
- Adding extra tabs to the GUI, in which more additional features can then be added
- Adding custom configuration checks
- Adding custom elements to the server pack configuration tab

For a list of plugins, check out
the [ServerPackCreator Addons Overview](https://serverpackcreator.de/addons)

### Installing a plugin

If you have a plugin you would like to enhance your ServerPackCreator-experience with, simply
download it and put it into the `plugins`-directory which resides in the base-directory of
ServerPackCreator.

```
ServerPackCreator
├── lang
├── logs
│   └── archive
├── plugins <--------- 
├── server-packs
│   ├── Survive Create Prosper 4 custom (1)
│   └── World of Dragons II
├── server_files
└── work
    ├── modpacks
    └── temp
```

### Disabling a plugin

In order to deactivate any installed plugins, edit the `disabled.txt`-file in the `plugins`-directory.
If these don't exist, create them.

```
ServerPackCreator
├── lang
├── logs
├── plugins
│   ├── ExamplePlugin-3.0.5.jar
│   └── disabled.txt <------
├── server-packs
├── server_files
└── work
    └── ...
```

Then, find the plugin ID of the installed plugins. This can be mentioned in the pluginss repository, but
can also be found in the pluginss manifest.

`SomePlugin-3.0.5.jar\META-INF\MANIFEST.MF`.
Look for the entry `Plugin-Id:`, for example: `Plugin-Id: example-plugin`

Then, in your `disabled.txt`, add a new line containing `example-plugin`, or rather, whatever ID of
any plugins you want to deactivate:

```
########################################
# - Load all plugins except these.   - #
# - Add one plugin-id per line.      - #
########################################
example-plugin
```

**Important:** If ServerPackCreator was running during the disabling of an plugins, you need to
restart it in order for the plugins to become disabled.

#### Example plugin for ServerPackCreator

This repository contains an example plugin. Available at [Example Plugin](serverpackcreator-plugin-example)

ServerPackCreator provides several extension endpoints for [pf4j plugins](https://github.com/pf4j/pf4j), to add
additional functionality. This example plugin demonstrates an implementation for all available extension endpoints of ServerPackCreator.

The example plugin demonstrates how extension for ServerPackCreator are implemented, one small example for every extension
point available in ServerPackCreator.

#### Available Extensions

##### Configuration Panel Extension

The configuration panel is intended to let you add a panel in which you, or the user of your plugin, may
configure something for any of the extensions added by your plugin.

![configpanel](img/configpanel.png)

The above example lets you configure four text-fields, one for each extension point used during server pack
configuration checking and server pack generation. More on this in **Configuration Check Extension**.

Extension configurations are saved to the serverpackcreator.conf of the server pack and re-loaded along
with everything else, like the Minecraft version, modloader and modloader version etc.

##### Tab Extension

Tab extensions allow you to add whole tabs to the GUI of ServerPackCreator. These additional tabs are intended
to let you add text-fields and such, which allow you to configure your global plugin configuration.
You may add anything you want to it. The sky is the limit!

![tab](img/tabextension.png)

The above example adds a button which, when pressed, opens a minimalistic Tetris game in a new window.
It's not supposed to be actually that entertaining, but rather to demonstrate that you can do what you want inside
your tab.

Below the big button are some text-fields which allow you to change some values of the global plugin-wide configuration.
Global plugin-configurations are handed to you by ServerPackCreator when the tab is instantiated.

Global plugin-configurations are passed to every extension, along with any available extension-specific configuration,
automatically, so you don't have to worry about anything other than actually saving changes you made in the tab.

Maybe have a timer auto-save every few seconds? Your tab, your choice! 😁

##### Configuration Check Extension

The configuration check extension point allows you to run your own config checks, be that on any of the
already available data from the server pack config tab, or your own data from the configuration panel, or your
own tab, or whatever else you may want to check.

![check](img/configcheck.png)

The above example simply checks whether the string in `text` of the passed `CommentedConfig` in a list
of passed configs contains text. If it does, then we add a custom error message to the list of errors encountered
during configuration checks.
That list is then displayed to the user after the configurations checks have all run.

Make use of this extension point in combination with the **Configuration Panel Extension** and/or **Tab Extension** in order to
check user input for any errors!

##### Pre Server Pack Generation Extension

The Pre Server Pack Generation extensions run, as the name implies, *right before* the generation of a server pack really begins.
You may use this to prepare the environment for any of the tailing extensions.

![pregen](img/pregen.png)

The above example shows the run of a PreGen extension, with the global plugin configuration as well as the extension-specific
extension passed to it by ServerPackCreator.

##### Pre Server Pack ZIP-archive Creation Extension

The Pre Server Pack ZIP-archive Creation extensions run, as the name implies, *right before* the creation of the server packs ZIP-archive is, or would be,
started. Want to add any files to the ZIP-archive? Or make sure some file doesn't make it into the ZIP-archive?

![prezip](img/prezip.png)

The above example shows the run of a PreZip extension, with the global plugin configuration as well as the extension-specific
extension passed to it by ServerPackCreator.

##### Post Server Pack Generation Extension

The Post Server Pack Generation extensions run, as the name implies, *after* the generation of a server pack has finished.
Want to add any files to the server pack, but don't want them to end up in the ZIP-archive? Maybe download,
install and configure DynMap with some render-data? This would be the place to do that!

![postgen](img/postgen.png)

The above example shows the run of a PreGen extension, with the global plugin configuration as well as the extension-specific
extension passed to it by ServerPackCreator.

#### Listeners

In addition to extensions you may also register a variety of listeners to run your own code. Adding those listeners is
easier than writing extensions, but they're also more restricted in the values you get to work with.

Here's a very basic example, just to give you an idea how much easier the listeners are, compared to the extensions:

```kotlin
        val genericListener = object : SPCGenericListener {
            override fun run() {
                println("Helloooooo. I'm a SPCGenericListener!")
                println("Helloooooo. I'm a SPCGenericListener!")
                println("Helloooooo. I'm a SPCGenericListener!")
            }

        }
        val configListener = object : SPCConfigCheckListener {
            override fun run(packConfig: PackConfig, configCheck: ConfigCheck) {
                println("Helloooooo. I'm a SPCConfigCheckListener!")
                println(packConfig.modpackDir)
            }

        }
        val preServerPackListener = object : SPCPreServerPackGenerationListener {
            override fun run(packConfig: PackConfig, serverPackPath: Path) {
                println("Helloooooo. I'm a SPCPreServerPackGenerationListener!")
                println(packConfig.modpackDir)
                println(serverPackPath.toString())
            }

        }
        val preZipListener = object : SPCPreServerPackZipListener {
            override fun run(packConfig: PackConfig, serverPackPath: Path) {
                println("Helloooooo. I'm a SPCPreServerPackZipListener!")
                println(packConfig.modpackDir)
                println(serverPackPath.toString())
            }

        }
        val postGenListener = object : SPCPostGenListener {
            override fun run(packConfig: PackConfig, serverPackPath: Path) {
                println("Helloooooo. I'm a SPCPostGenListener!")
                println(packConfig.modpackDir)
                println(serverPackPath.toString())
            }

        }

        ApiWrapper.api().configurationHandler.addEventListener(genericListener)
        ApiWrapper.api().configurationHandler.addEventListener(configListener)
        ApiWrapper.api().serverPackHandler.addEventListener(genericListener)
        ApiWrapper.api().serverPackHandler.addEventListener(preServerPackListener)
        ApiWrapper.api().serverPackHandler.addEventListener(preZipListener)
        ApiWrapper.api().serverPackHandler.addEventListener(postGenListener)
```

---

See now why the ConfigPanel, ConfigCheck and Tab extensions are so nice to have?
The possibilities are (almost) **endless**!😁

#### The reason for allowing ServerPackCreator to run plugins:

Some people need additional functionality for their server packs, or have some additional wishes for
them. Some of those things may not fit into the core functionality of ServerPackCreator itself.

It may also be that it is such a niche feature, that I either don't have the time to code it in, or
simply don't want to. Maybe it doesn't fit into the overall design of ServerPackCreator, too. Who knows, it could be any
of those reasons or another.

**Hence, the plugin functionality.**

This allows people to write their own plugins to expand the functionality of ServerPackCreator with
their own features as they see fit.

#### Adding your own

A curated list of officially acknowledged plugins can be found at [serverpackcreator.de/addons](https://serverpackcreator.de/addons) (also reachable as [addons.griefed.de](https://addons.griefed.de))

How to get your own plugin into this list:

If you have written your own plugin for ServerPackCreator and you would like to see it added here,
please open an issue over at [ServerPackCreator](https://github.com/Griefed/ServerPackCreator/issues/new?assignees=Griefed&labels=documentation&template=documentation-request.yml&title=%5BDocumentation%5D%3A+), using the Documentation template.

For a plugin to be accepted, you must at least provide:
- The name of and link to the repository, and therefore the plugin.
- The owner of the repository, and therefore the plugin.
- The branch of the repository where the main code resides in.
- A description of the plugin.

## Configuration

### serverpackcreator.conf

The serverpackcreator.conf file allows you to customize a couple of different things:

| Variable                                                   | Description                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
|------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| modpackDir                                                 | The path to the directory/ZIP-archive where your modpack resides in.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| [[inclusions]]                                             | Each inclusion-specification ensures that the file or directory from `source` gets included in your server pack one way or another.<br>A basic configuration usually contains the `mods` and `config` directories. No need to prefix them with the path to your modpack.<br>ServerPackCreator will take care of that automatically by itself.<br>If you want to include files or folders *outside* of your modpack, then you will need to specify the whole path.<br>Below are some examples for including files from your modpack (`mods` and `config`) as well as files and folders from outside the modpack.<br>[[inclusions]]<br>&nbsp;&nbsp;&nbsp;&nbsp;destination = ""<br>&nbsp;&nbsp;&nbsp;&nbsp;exclusionFilter = "config/bluemap/.*"<br>&nbsp;&nbsp;&nbsp;&nbsp;source = "config"<br>&nbsp;&nbsp;&nbsp;&nbsp;inclusionFilter = ""<br>[[inclusions]]<br>&nbsp;&nbsp;&nbsp;&nbsp;destination = ""<br>&nbsp;&nbsp;&nbsp;&nbsp;exclusionFilter = ""<br>&nbsp;&nbsp;&nbsp;&nbsp;source = "mods"<br>&nbsp;&nbsp;&nbsp;&nbsp;inclusionFilter = ""<br>[[inclusions]]<br>&nbsp;&nbsp;&nbsp;&nbsp;destination = "SomeFiles"<br>&nbsp;&nbsp;&nbsp;&nbsp;exclusionFilter = ""<br>&nbsp;&nbsp;&nbsp;&nbsp;source = "C:\\Some\\Path\\With\\Files"<br>&nbsp;&nbsp;&nbsp;&nbsp;inclusionFilter = ""<br>[[inclusions]]<br>&nbsp;&nbsp;&nbsp;&nbsp;destination = "somefiles"<br>&nbsp;&nbsp;&nbsp;&nbsp;exclusionFilter = ""<br>&nbsp;&nbsp;&nbsp;&nbsp;source = "/home/myuser/some/files"<br>&nbsp;&nbsp;&nbsp;&nbsp;inclusionFilter = ""<br>[[inclusions]]<br>&nbsp;&nbsp;&nbsp;&nbsp;destination = "MyInstructions.md"<br>&nbsp;&nbsp;&nbsp;&nbsp;exclusionFilter = ""<br>&nbsp;&nbsp;&nbsp;&nbsp;source = "C:\\MyAwesomeModpack\\Stuff\\HowTo.md"<br>&nbsp;&nbsp;&nbsp;&nbsp;inclusionFilter = ""<br>[[inclusions]]<br>&nbsp;&nbsp;&nbsp;&nbsp;destination = "MyInstructions.md"<br>&nbsp;&nbsp;&nbsp;&nbsp;exclusionFilter = ""<br>&nbsp;&nbsp;&nbsp;&nbsp;source ="/home/myuser/my_awesome_modpack/HOWTO.md"<br>&nbsp;&nbsp;&nbsp;&nbsp;inclusionFilter = "" |
| [scripts]<br>&nbsp;&nbsp;&nbsp;&nbsp;SPC_JAVA_SPC = "java" | Path to the Java Installation. On Linux systems use `which java` to find the location of your Java install. On Windows use `where java` and exclude the `.exe`-part. Note, that changing this value only affects the *unzipped* server pack's `variables.txt`. The one in the *zipped* server pack is unaffected by this setting and will always point to `java` to increase compatibility with users who download the *zipped* server pack.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| minecraftVersion                                           | The version of Minecraft for which to install the modloader server. The same version of Minecraft your modpack uses.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| modLoader                                                  | Which modloader to install. Must be either "Forge", "NeoForge", "Fabric", "Quilt" or "LegacyFabric". The same modloader your modpack uses.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| modLoaderVersion                                           | Specific Modloader version to install the server in the serverpack. The same version your modpack uses.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| includeServerIcon                                          | Whether to include server-icon.png in your serverpack. Must be `true` or `false`.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| includeServerProperties                                    | Whether to include server.properties in your serverpack. Must be `true` or `false`.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| includeZipCreation                                         | Whether to create a zip-file of your serverpack, saved in the directory you specified with `modpackDir`. Must be `true` or `false`.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| javaArgs                                                   | JVM flags / Java Args to add to the generated start-scripts. Set to "empty" to not use any in your start-scripts.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| serverPackSuffix                                           | A suffix to append to the name of the server pack directory and server pack ZIP-archive. Illegal characters are / < > : " \ &#124; ? * # % & { } $ ! ' @ + ´ \` = and must not end with a SPACE<code>&#32;&#32;</code> or a DOT<code>&#32;.&#32;&#32;</code>                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| serverIconPath                                             | Path to a custom server-icon.png-file to include in the server pack.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| serverPropertiesPath                                       | Path to a custom server.properties-file to include in the server pack.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |

### serverpackcreator.properties

```properties
de.griefed.serverpackcreator.configuration.aikar=-Xms4G -Xmx4G -XX\:+UseG1GC -XX\:+ParallelRefProcEnabled -XX\:MaxGCPauseMillis\=200 -XX\:+UnlockExperimentalVMOptions -XX\:+DisableExplicitGC -XX\:+AlwaysPreTouch -XX\:G1NewSizePercent\=30 -XX\:G1MaxNewSizePercent\=40 -XX\:G1HeapRegionSize\=8M -XX\:G1ReservePercent\=20 -XX\:G1HeapWastePercent\=5 -XX\:G1MixedGCCountTarget\=4 -XX\:InitiatingHeapOccupancyPercent\=15 -XX\:G1MixedGCLiveThresholdPercent\=90 -XX\:G1RSetUpdatingPauseTimePercent\=5 -XX\:SurvivorRatio\=32 -XX\:+PerfDisableSharedMem -XX\:MaxTenuringThreshold\=1 -Dusing.aikars.flags\=https\://mcflags.emc.gs -Daikars.new.flags\=true
de.griefed.serverpackcreator.configuration.directories.mustinclude=addonpacks,blueprints,config,configs,customnpcs,defaultconfigs,global_data_packs,global_packs,kubejs,maps,mods,openloader,scripts,shrines-saves,structures,structurize,worldshape,Zoestria
de.griefed.serverpackcreator.configuration.directories.serverpacks=
de.griefed.serverpackcreator.configuration.directories.shouldexclude=animation,asm,cache,changelogs,craftpresence,crash-reports,downloads,icons,libraries,local,logs,overrides,packmenu,profileImage,profileImage,resourcepacks,screenshots,server_pack,shaderpacks,simple-rpc,tv-cache
de.griefed.serverpackcreator.configuration.fallback.updateurl=https\://raw.githubusercontent.com/Griefed/ServerPackCreator/main/serverpackcreator-api/src/main/resources/serverpackcreator.properties
de.griefed.serverpackcreator.configuration.fallbackmodslist=3dskinlayers-,Absolutely-Not-A-Zoom-Mod-,AdvancedChat-,AdvancedChatCore-,AdvancedChatHUD-,AdvancedCompas-,Ambience,AmbientEnvironment-,AmbientSounds_,AnimaticaReforged-,AreYouBlind-,Armor Status HUD-,ArmorSoundTweak-,BH-Menu-,Batty's Coordinates PLUS Mod,BetterAdvancements-,BetterAnimationsCollection-,BetterModsButton-,BetterDarkMode-,BetterF3-,BetterFog-,BetterFoliage-,BetterPingDisplay-,BetterPlacement-,BetterTaskbar-,BetterThirdPerson,BetterTitleScreen-,Blur-,BorderlessWindow-,CTM-,ChunkAnimator-,Clear-Water-,ClientTweaks_,CompletionistsIndex-,Controller Support-,Controlling-,CraftPresence-,CullLessLeaves-Reforged-,CustomCursorMod-,CustomMainMenu-,DefaultOptions_,DefaultSettings-,DeleteWorldsToTrash-,DetailArmorBar-,Ding-,DistantHorizons-,DripSounds-,Durability101-,DurabilityNotifier-,DynamicSurroundings-,DynamicSurroundingsHuds-,EasyLAN-,EffectsLeft-,EiraMoticons_,EnchantmentDescriptions-,EnhancedVisuals_,EquipmentCompare-,EuphoriaPatcher-,FPS-Monitor-,FabricCustomCursorMod-,FadingNightVision-,Fallingleaves-,FancySpawnEggs,FancyVideo-API-,farsight-,FirstPersonMod,FogTweaker-,ForgeCustomCursorMod-,FpsReducer-,FpsReducer2-,FullscreenWindowed-,GameMenuModOption-,HealthOverlay-,HeldItemTooltips-,HorseStatsMod-,ImmediatelyFastReforged-,InventoryEssentials_,InventoryHud_[1.17.1].forge-,InventorySpam-,InventoryTweaks-,ItemBorders-,ItemLocks-,ItemPhysicLite_,ItemStitchingFix-,JBRA-Client-,JustEnoughCalculation-,JustEnoughEffects-,JustEnoughProfessions-,LeaveMyBarsAlone-,LLOverlayReloaded-,LOTRDRP-,LegendaryTooltips,LegendaryTooltips-,LightOverlay-,MinecraftCapes,MineMenu-,MoBends,ModernUI-,MouseTweaks-,MyServerIsCompatible-,Neat,Neat-,NekosEnchantedBooks-,NoAutoJump-,NoFog-,Notes-,NotifMod-,OldJavaWarning-,OptiFine,OptiFine_,OptiForge,OptiForge-,OverflowingBars-,PackMenu-,PackModeMenu-,PickUpNotifier-,Ping-,PingHUD-,PresenceFootsteps-,RPG-HUD-,ReAuth-,Reforgium-,ResourceLoader-,ResourcePackOrganizer,Ryoamiclights-,RyoamicLights-,ShoulderSurfing-,ShulkerTooltip-,SimpleDiscordRichPresence-,SimpleWorldTimer-,SoundFilters-,SpawnerFix-,StylishEffects-,TextruesRubidiumOptions-,TRansliterationLib-,TipTheScales-,Tips-,Toast Control-,Toast-Control-,ToastControl-,TravelersTitles-,VoidFog-,VR-Combat_,WindowedFullscreen-,WorldNameRandomizer-,YeetusExperimentus-,YungsMenuTweaks-,[1.12.2]DamageIndicatorsMod-,[1.12.2]bspkrscore-,antighost-,anviltooltipmod-,appleskin-,armorchroma-,armorpointspp-,auditory-,authme-,auto-reconnect-,autojoin-,autoreconnect-,axolotl-item-fix-,backtools-,bannerunlimited-,beenfo-1.19-,better-recipe-book-,betterbiomeblend-,bhmenu-,blur-,borderless-mining-,cat_jam-,catalogue-,charmonium-,chat_heads-,cherishedworlds-,cirback-1.0-,classicbar-,clickadv-,clienttweaks-,combat_music-,connectedness-,controllable-,cullleaves-,cullparticles-,custom-crosshair-mod-,customdiscordrpc-,darkness-,dashloader-,defaultoptions-,desiredservers-,discordrpc-,drippyloadingscreen-,drippyloadingscreen_,durabilitytooltip-,dynamic-fps-,dynamic-music-,dynamiclights-,dynmus-,effective-,eggtab-,eguilib-,eiramoticons-,embeddium-,enchantment-lore-,entity-texture-features-,entityculling-,essential_,exhaustedstamina-,extremesoundmuffler-,fabricemotes-,fancymenu_,fancymenu_video_extension,fast-ip-ping-,flickerfix-,fm_audio_extension_,forgemod_VoxelMap-,freelook-,galacticraft-rpc-,gamestagesviewer-,gpumemleakfix-,grid-,helium-,hiddenrecipebook_,hiddenrecipebook-,infinitemusic-,inventoryprofiles,invtweaks-,itemzoom,itlt-,jeed-,jehc-,jeiintegration_,just-enough-harvestcraft-,justenoughbeacons-,justenoughdrags-,justzoom_,keymap-,keywizard-,lazurite-,lazydfu-,lib39-,light-overlay-,lightfallclient-,lightspeed-,loadmyresources_,lock_minecart_view-,lootbeams-,lwl-,macos-input-fixes-,magnesium_extras-,maptooltip-,massunbind,mcbindtype-,mcwifipnp-,medievalmusic-,memoryusagescreen-,mightyarchitect-,mindful-eating-,minetogether-,mobplusplus-,modcredits-,modernworldcreation_,modnametooltip-,modnametooltip_,moreoverlays-,mousewheelie-,movement-vision-,multihotbar-,music-duration-reducer-,musicdr-,neiRecipeHandlers-,ngrok-lan-expose-mod-,no_nv_flash-,nopotionshift_,notenoughanimations-,oculus-,ornaments-,overloadedarmorbar-,panorama-,paperdoll-,physics-mod-,phosphor-,preciseblockplacing-,radon-,realm-of-lost-souls-,rebind_narrator-,rebind-narrator-,rebindnarrator-,rebrand-,reforgium-,replanter-,rrls-,rubidium-,rubidium_extras-,screenshot-to-clipboard-,servercountryflags-,shutupexperimentalsettings-,shutupmodelloader-,signtools-,simple-rpc-,simpleautorun-,smartcursor-,smarthud-,smoothboot-,smoothfocus-,sodium-fabric-,sounddeviceoptions-,soundreloader-,spoticraft-,skinlayers3d-forge,textrues_embeddium_options-,tconplanner-,timestamps-,tooltipscroller-,torchoptimizer-,torohealth-,totaldarkness,toughnessbar-,watermedia-,whats-that-slot-forge-,wisla-,xenon-,xlifeheartcolors-,yisthereautojump-
de.griefed.serverpackcreator.configuration.hastebinserver=https\://haste.zneix.eu/documents
de.griefed.serverpackcreator.configuration.modswhitelist=Ping-Wheel-
de.griefed.serverpackcreator.home=/home/griefed/ServerPackCreator
de.griefed.serverpackcreator.java=
de.griefed.serverpackcreator.language=en_GB
de.griefed.serverpackcreator.minecraft.snapshots=false
de.griefed.serverpackcreator.script.java.autoupdate=true
de.griefed.serverpackcreator.serverpack.autodiscovery.enabled=true
de.griefed.serverpackcreator.serverpack.autodiscovery.filter=START
de.griefed.serverpackcreator.serverpack.cleanup.enabled=true
de.griefed.serverpackcreator.serverpack.overwrite.enabled=true
de.griefed.serverpackcreator.serverpack.zip.exclude=minecraft_server.MINECRAFT_VERSION.jar,server.jar,libraries/net/minecraft/server/MINECRAFT_VERSION/server-MINECRAFT_VERSION.jar
de.griefed.serverpackcreator.serverpack.zip.exclude.enabled=true
de.griefed.serverpackcreator.spring.generation-ip-restriction.enabled=true
de.griefed.serverpackcreator.spring.generation-ip-restriction.hourly-limit=10
de.griefed.serverpackcreator.spring.generation-queue.capacity=50
de.griefed.serverpackcreator.spring.quarantine.budget-mb=0
de.griefed.serverpackcreator.spring.quarantine.free-space-floor-mb=5120
de.griefed.serverpackcreator.spring.reset.enabled=false
de.griefed.serverpackcreator.spring.schedules.database.cleanup=0 0 0 * * *
de.griefed.serverpackcreator.spring.schedules.files.cleanup=0 30 0 * * *
de.griefed.serverpackcreator.spring.schedules.reset=0 0 0 * * *
de.griefed.serverpackcreator.spring.schedules.versions.refresh=0 0 0 * * *
de.griefed.serverpackcreator.spring.security.ban-uploader-ip=true
de.griefed.serverpackcreator.spring.security.clamav.enabled=false
de.griefed.serverpackcreator.spring.security.clamav.fail-open=false
de.griefed.serverpackcreator.spring.security.clamav.host=localhost
de.griefed.serverpackcreator.spring.security.clamav.max-concurrent-scans=10
de.griefed.serverpackcreator.spring.security.clamav.port=3310
de.griefed.serverpackcreator.spring.security.clamav.timeout-seconds=900
de.griefed.serverpackcreator.spring.security.ip-blacklist=
de.griefed.serverpackcreator.spring.security.ip-whitelist=
de.griefed.serverpackcreator.spring.upload-ip-restriction.enabled=true
de.griefed.serverpackcreator.spring.upload-ip-restriction.hourly-limit=5
de.griefed.serverpackcreator.versioncheck.prerelease=false
de.griefed.serverpackcreator.serverpack.script.template.bat=
de.griefed.serverpackcreator.serverpack.script.template.ps1=
de.griefed.serverpackcreator.serverpack.script.template.sh=
de.griefed.serverpackcreator.serverpack.java.template.ps1=
de.griefed.serverpackcreator.serverpack.java.template.sh=
de.griefed.serverpackcreator.serverpack.update=false
de.griefed.serverpackcreator.serverpack.update.protected=banned-ips.json,banned-players.json,crash-reports,eula.txt,logs,ops.json,server.properties,usercache.json,variables.txt,whitelist.json,world,world_nether,world_the_end
# Webservice-specific props
server.port=8080
server.tomcat.accesslog.directory=logs
server.tomcat.accesslog.enabled=true
server.tomcat.accesslog.file-date-format=_yyyy-MM-dd
server.tomcat.accesslog.pattern=common
server.tomcat.accesslog.prefix=tomcat_access
server.tomcat.accesslog.suffix=.log
server.tomcat.basedir=
spring.application.name=ServerPackCreator
spring.mongodb.uri=mongodb\://<USER>:<PASSWORD>@localhost\:27017/serverpackcreatordb
spring.output.ansi.enabled=ALWAYS
spring.servlet.multipart.max-file-size=5000MB
spring.servlet.multipart.max-request-size=5000MB
```

| Property                                                             | Description                                                                                                                                                                            |
|----------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| de.griefed.serverpackcreator.configuration.aikar                     | Aikars commonly used Minecraft server JVM flags to potentially increase the performance of your Minecraft server.                                                                      |
| de.griefed.serverpackcreator.configuration.directories.mustinclude   | List of directories which must be included in a server pack.                                                                                                                           |
| de.griefed.serverpackcreator.configuration.directories.serverpacks   | The directory in which server packs will be generated and stored in.                                                                                                                   |
| de.griefed.serverpackcreator.configuration.directories.shouldexclude | List of directories which should not be in a server pack.                                                                                                                              |
| de.griefed.serverpackcreator.configuration.fallback.updateurl        | URL to a Properties file which contains definitions for the clientside- and whitelist-mods to use as an update source during start-up.                                                 |
| de.griefed.serverpackcreator.configuration.fallbackmodslist          | Comma separated fallback-list of clientside-only mods. Do not edit this manually.                                                                                                      |
| de.griefed.serverpackcreator.configuration.hastebinserver            | Address of a HasteBin server to use for config and logs uploading.                                                                                                                     |
| de.griefed.serverpackcreator.configuration.modswhitelist             | Whitelisted mods which will always get included, no matter if they are present in the clienstide-list or detected by ServerPackCreator automatically.                                  |
| de.griefed.serverpackcreator.home                                    | The home-directory of ServerPackCreator. Only change this manually if you know what you are doing.                                                                                     |
| de.griefed.serverpackcreator.java                                    | Deprecated, read by nothing, removed in 11.0.0. Java is picked per Minecraft version.                                                                                                  |
| de.griefed.serverpackcreator.language                                | The language in which ServerPackCreator should run.                                                                                                                                    |
| de.griefed.serverpackcreator.minecraft.snapshots                     | `true` or `false`. Whether Minecraft snapshot versions should be available to the user in the GUI.                                                                                     |
| de.griefed.serverpackcreator.script.java.autoupdate                  | `true` or `false`. Whether the `java`-placeholder in the script settings of a server pack config should be updated with local Java paths (if they are configured accordingly).         |
| de.griefed.serverpackcreator.serverpack.autodiscovery.enabled        | `true` or `false`. Whether to try and determine sideness of mods in a modpack automatically and exclude them if they are clientside-only. Set this to `false` to disable it.           |
| de.griefed.serverpackcreator.serverpack.autodiscovery.filter         | Filter method by which to exclude user-specified clientside-only mods. `START`, `END`, `REGEX`, `CONTAIN`, `EITHER`                                                                    |
| de.griefed.serverpackcreator.serverpack.cleanup.enabled              | `true` or `false`. Whether to cleanup files after generating a server pack.                                                                                                            |
| de.griefed.serverpackcreator.serverpack.overwrite.enabled            | `true` or `false`. Whether an already existing server pack should be emptied before generating. Ignored when `serverpack.update` is enabled and the destination holds a previous server pack. |
| de.griefed.serverpackcreator.serverpack.zip.exclude                  | Files to exclude from the server pack ZIP-archive. You may use `MINECRAFT_VERSION` as a placeholder for the Minecraft version of your modpack/server pack if a files name contains it. | 
| de.griefed.serverpackcreator.serverpack.zip.exclude.enabled          | `true` or `false`. Whether exclusion of files from a server packs ZIP-archive is enabled.                                                                                              | 
| de.griefed.serverpackcreator.spring.reset.enabled                    | Web-only. `true` or `false`, default `false`. Whether the webservice deletes every modpack, server pack and record it holds on `spring.schedules.reset`. See [Resetting the Webservice](#resetting-the-webservice). |
| de.griefed.serverpackcreator.spring.schedules.database.cleanup       | Web-only. Cron-schedule at which checks are run and server packs cleaned up.                                                                                                           |
| de.griefed.serverpackcreator.spring.schedules.files.cleanup          | Web-only. Cron-schedule at which checks are run and files from server pack generations are cleaned up.                                                                                 |
| de.griefed.serverpackcreator.spring.schedules.reset                  | Web-only. Cron-schedule of the reset, default `0 0 0 * * *`. Read only while `spring.reset.enabled` is `true`; `-` means it never runs.                                                |
| de.griefed.serverpackcreator.spring.schedules.versions.refresh       | Web-only. Cron-schedule at which the available Minecraft, Forge and Fabric versions are refreshed.                                                                                     |
| de.griefed.serverpackcreator.spring.security.ban-uploader-ip         | Web-only. `true` or `false`, default `true`. Whether an address that uploaded a threat is refused every API request for 24 hours. See [Bans](#bans). |
| de.griefed.serverpackcreator.spring.security.clamav.enabled          | Web-only. `true` or `false`, default `false`. Whether ClamAV scans every upload before it is stored. See [Scanning Uploads](#scanning-uploads). |
| de.griefed.serverpackcreator.spring.security.clamav.fail-open        | Web-only. `true` or `false`, default `false`. Whether an upload is stored unscanned while clamd cannot be reached, instead of being refused. |
| de.griefed.serverpackcreator.spring.security.clamav.host             | Web-only. The host clamd listens on, default `localhost`.                                                                              |
| de.griefed.serverpackcreator.spring.security.clamav.max-concurrent-scans | Web-only. How many uploads are scanned at once, `1` to `64`, default `10`. Must not exceed clamd's `MaxThreads`.                 |
| de.griefed.serverpackcreator.spring.security.clamav.port             | Web-only. The TCP port clamd listens on, default `3310`.                                                                               |
| de.griefed.serverpackcreator.spring.security.clamav.timeout-seconds  | Web-only. How many seconds one scan may take in total, the transfer included, default `900`.                                         |
| de.griefed.serverpackcreator.spring.security.ip-blacklist            | Web-only. Comma-separated addresses and CIDR ranges that are refused every API request, empty by default. See [Whitelisting and Blacklisting Addresses](#whitelisting-and-blacklisting-addresses). |
| de.griefed.serverpackcreator.spring.security.ip-whitelist            | Web-only. Comma-separated addresses and CIDR ranges that are never banned, empty by default. See [Whitelisting and Blacklisting Addresses](#whitelisting-and-blacklisting-addresses). |
| de.griefed.serverpackcreator.spring.upload-ip-restriction.enabled    | Web-only. `true` or `false`, default `true`. Whether the webservice limits how many modpacks one address may upload in any hour. Only `false` switches it off. See [Limiting Uploads](#limiting-uploads). |
| de.griefed.serverpackcreator.spring.upload-ip-restriction.hourly-limit | Web-only. How many uploads one address may make in any hour, default `5`. A value that is not a whole number of at least 1 falls back to `5`. |
| de.griefed.serverpackcreator.spring.generation-ip-restriction.enabled | Web-only. `true` or `false`, default `true`. Whether the webservice limits how many server pack generations one address may request in any hour. Only `false` switches it off. See [Limiting Generations](#limiting-generations). |
| de.griefed.serverpackcreator.spring.generation-ip-restriction.hourly-limit | Web-only. How many generations one address may request in any hour, default `10`. A value that is not a whole number of at least 1 falls back to `10`. |
| de.griefed.serverpackcreator.spring.generation-queue.capacity        | Web-only. How many server pack generations may be queued or running at once, default `50`. A value that is not a whole number of at least 1 falls back to `50`. |
| de.griefed.serverpackcreator.spring.quarantine.budget-mb | Web-only. How many MiB the uploads waiting for their virus scan may hold together, default `0`, which sets no budget. An upload that would pass it is refused with `503`. A value that is not a whole number of at least 0 falls back to `0` and logs a warning. |
| de.griefed.serverpackcreator.spring.quarantine.free-space-floor-mb | Web-only. How many MiB must stay free on the quarantine's disk once an upload has landed, default `5120`. An upload that would leave less is refused with `503`. A value that is not a whole number of at least 0 falls back to `5120` and logs a warning. |
| de.griefed.serverpackcreator.versioncheck.prerelease                 | `true` or `false`. Whether to check for available pre-releases, too, when checking for updates.                                                                                        |
| de.griefed.serverpackcreator.serverpack.script.template.bat          | Path to the default Batch-template used for start-script generation.                                                                                                                   |
| de.griefed.serverpackcreator.serverpack.script.template.ps1          | Path to the default PowerShell-template used for start-script generation.                                                                                                              |
| de.griefed.serverpackcreator.serverpack.script.template.sh           | Path to the default Shell-template used for start-script generation.                                                                                                                   |
| de.griefed.serverpackcreator.serverpack.java.template.ps1            | Path to the default PowerShell-template used for Java-installation-script generation.                                                                                                  |
| de.griefed.serverpackcreator.serverpack.java.template.sh             | Path to the default Shell-template used for Java-installation-script generation.                                                                                                       |
| de.griefed.serverpackcreator.serverpack.update                       | `true` or `false`. Whether ServerPackCreator should update a server pack it previously generated, instead of replacing it. Takes precedence over `serverpack.overwrite.enabled`.        |
| de.griefed.serverpackcreator.serverpack.update.protected              | Comma-separated paths, relative to the server pack, which an update must never delete or overwrite, and which are never put into the ZIP-archive. A directory covers everything inside it. Your entries are added to the defaults; they never replace them. |

If at any point you wish to override one of these properties (apart from the ones which get dynamically updated), you may
place an `overrides.properties` in your ServerPackCreator home-directory. Any property in that file will override any
already existing one during start-up. Check the logs when using overrides, as any property loaded from your overrides will be printed to the
logs, too.


If any `spring.*` or `server.*` property above has no description in the table below, it is not to be touched. Changing any of
these can break ServerPackCreator or cause otherwise unwanted behaviour.
Changes to properties not described below are not supported. If you changed a property you were not
meant to fiddle around with, do not report an issue. Such issues will be closed without further
comment.


| Property                                  | Description                                                               |
|-------------------------------------------|---------------------------------------------------------------------------|
| server.port                               | The port at which ServerPackCreator as a webservice will be available at. |
| spring.mongodb.uri                        | URL to your MongoDB host, port and database                               |
| spring.servlet.multipart.max-file-size    | Maximum filesize for uploads.                                             |
| spring.servlet.multipart.max-request-size | Maximum request size for file uploads.                                    |
| spring.config.import                      | Additional properties-file to import properties from.                     |

The webservice's own `application.properties` decides what a failed request is answered with.
`spring.web.error.include-message=always` gives a failed API request a `ProblemDetail` whose `detail` is the error's
message, and `spring.web.error.whitelabel.enabled=false` keeps Spring Boot's own error page away, since a failed page
request goes to ServerPackCreator's error page instead. A stack trace is never included. These replace
`server.error.include-message` and `server.error.whitelabel.enabled`, which Spring Boot 4 no longer reads, so an
`overrides.properties` that still sets the old names changes nothing.

## i18n in ServerPackCreator

If you wish to run ServerPackCreator with your locale (if it is already supported), you can either:

1. Run `java -jar ServerPackCreator-X.X.X.jar -lang your_locale` for
   example `java -jar ServerPackCreator-X.X.X.jar -lang en_GB`. This will create the
   lang.properties-file with your specified locale.
2. Running `java -jar ServerPackCreator-x.x.x.jar` without `-lang en_GB` or any other language will
   set the locale to en_us by default and create the lang.properties-file.
3. Modify the `serverpackcreator.properties`-file in the same directory as
   ServerPackCreator-X-X-X.jar and set your locale like this `lang=your_locale` for
   example `lang=en_GB`

If you want to contribute translations to ServerPackCreator, check out the `serverpackcreator-api/src/main/i18n`-directory containing already available
translations to see how they are set up. Then, make your changes, test them, and open a pull request on GitHub according
to the `CONTRIBUTING.md`.

### Adding a translation

Say you want to translate ServerPackCreator to german. You would need to add the file `Translations_de_DE.properties`

In the english properties, you will see entries like

```properties
menubar.gui.menu.file=File
menubar.gui.menu.edit=Edit
menubar.gui.menu.view=View
menubar.gui.menu.about=About
menubar.gui.menu.help=Help
```

So, in order to translate them to german, in your `Translations_de_DE.properties`-file, you would add

```properties
menubar.gui.menu.file=Datei
menubar.gui.menu.edit=Bearbeiten
menubar.gui.menu.view=Ansicht
menubar.gui.menu.about=Info
menubar.gui.menu.help=Hilfe
```

Then, either in your `serverpackcreator.properties`
set `de.griefed.serverpackcreator.language=de_DE` or launch ServerPackCreator with the
argument `-lang=de_DE`.

Voila! The menubar will now have german translations!

Keep in mind when using languages other than `en_GB`: Any key not found in your currently set
language will fall back to the english default.

## Deleting Server Packs in the Webservice

Since Server Packs generated by the webservice of ServerPackCreator are meant to be served internally, there is currently no
comfortable way of deleting them from the web-ui. Such a functionality may come in a later version, though. If you have a
good idea, let me know via Discord or an issue on GitHub.

That being said: You can delete a server pack by removing the corresponding file from the filesystem.
1. Connect to the database using your favourite software
2. List the entries in the `server_pack`-table
3. Identify the server pack you want to remove. You may use the ID in the table in combination with the webui for this, for example.
4. Note down the `fileid` of the desired server pack
5. Delete the server pack from the `server-packs`-directory which has the previously noted ID as its name.
6. Wait till the `de.griefed.serverpackcreator.spring.schedules.database.cleanup`-schedule runs. The server pack will be deleted from the database.

## How Long Data Is Kept

The webservice keeps what it stores until someone deletes it: uploaded modpacks and the server packs generated from
them, their run configurations, the history of the generation queue, and the record of every download. It runs no
age-based cleanup of any of them and promises no retention period. Keeping them bounded is up to you as the operator.

Only three things remove any of it:
- the nightly database cleanup, which deletes a modpack whose archive is gone, or whose build failed while it holds no
  server pack, and a server pack whose archive is gone. A modpack with server packs survives a failed regeneration, which
  anyone may request. The server packs of a modpack it deletes stay, listed and downloadable, because someone may still
  be using one;
- the nightly file cleanup, which deletes files no record names;
- the optional reset (below), which wipes everything.

Every list route reads its page through an index, so a page stays cheap to read as these records grow. ServerPackCreator
creates its indexes once it has started, so the first start after an upgrade that adds one builds it over the records
already there. MongoDB keeps serving meanwhile, and locks the collection only briefly, at the start and the end of the
build; see MongoDB's [Index Builds on Populated Collections](https://www.mongodb.com/docs/manual/core/index-creation/).

## Resetting the Webservice

A webservice open to everyone collects modpacks and server packs. With
`de.griefed.serverpackcreator.spring.reset.enabled=true`, ServerPackCreator deletes everything its webservice has
produced on the schedule in `de.griefed.serverpackcreator.spring.schedules.reset`: by default every day at midnight,
`0 0 0 * * *` (the six fields are second, minute, hour, day of month, month and day of week). The reset is **off** by
default. While it is on, the web UI shows a countdown to the next reset, and in the last ten minutes it warns that
anything uploaded now will be lost.

A reset deletes:
- every uploaded modpack and every generated server pack, from the database, from GridFS and from the `modpacks` and
  `server-packs` directories;
- every run configuration, download record, error entry and queue event.

The statistics are counted from those records, so they start again from zero.

A reset keeps the Minecraft and modloader manifests, the version caches and ServerPackCreator's own settings.

While a reset runs:
- uploads and generation requests are answered with `503 Service Unavailable` and a `Retry-After` header. **An upload
  still being received when the reset starts is lost**, and the uploader has to send it again afterwards;
- queued generations are dropped. A generation still running after five minutes is cancelled: it finishes in the
  background and its result is discarded;
- the database and file cleanups skip their turn.

Uploads and cleanups already running when the reset starts get a minute to finish. After that the reset goes ahead
without them, because what they would keep is about to be deleted, and its summary in the log is a warning saying so:
anything they store after the wipe stays until the next reset.

The `modpacks` and `server-packs` directories are emptied only when each is a real directory inside
ServerPackCreator's home directory. A server-packs directory configured somewhere else, a symbolic link, or a directory
that is or contains your user's home directory is left untouched, and the reset logs an error naming it. If the reset
cannot reach the database, it deletes no file and logs an error; the next reset completes the job. Any other step that
fails, deleting a file or pausing the generation queue, is logged as an error and the reset carries on with the rest;
its summary then reads `Reset INCOMPLETE`, and the next reset completes the job too.

The schedule follows the server's time zone. On the day the clocks go forward, the skipped hour does not happen, so a
reset scheduled inside it does not run that day; the countdown shows the run that will actually happen.

While the reset is enabled, an invalid schedule stops ServerPackCreator at startup with a message naming the property.
A schedule of `-` means the reset never runs.

In the Docker image, the variables `SPC_RESET_ENABLED` and `SPC_SCHEDULE_RESET` set the two properties.

## Limiting Uploads

A webservice open to everyone can be flooded with uploads, so ServerPackCreator limits how many modpacks one address
may upload: by default **five in any hour**. The limit is **on** by default, also on an installation upgraded from a
version without it; set `de.griefed.serverpackcreator.spring.upload-ip-restriction.enabled=false` to switch it off.

Each upload counts from the moment it is accepted until it is an hour old, so five uploads at 11:55 allow the next one
at 12:55, not at 12:00. An upload counts even when it then fails, for example because it is not a valid modpack or is
already stored.

| Property                                                                 | Default | Meaning                                                                                                                              |
|--------------------------------------------------------------------------|---------|--------------------------------------------------------------------------------------------------------------------------------------|
| `de.griefed.serverpackcreator.spring.upload-ip-restriction.enabled`      | `true`  | `false` switches the limit off. Any other value keeps it on and logs a warning.                                                      |
| `de.griefed.serverpackcreator.spring.upload-ip-restriction.hourly-limit` | `5`     | How many uploads one address may make in any hour. A value that is not a whole number of at least 1 falls back to `5` and logs a warning. |

Changes take effect on the next start. In the Docker image, the variables `SPC_UPLOAD_IP_RESTRICTION_ENABLED` and
`SPC_UPLOAD_IP_RESTRICTION_HOURLY_LIMIT` set the two properties.

An upload over the limit is refused before it is read, with `429 Too Many Requests`, a `Retry-After` header and a JSON
body whose `rejection` is `HOURLY_LIMIT` and whose `retryAfterSeconds` says when the next upload is accepted. The web UI
asks `GET /api/v2/modpacks/upload/allowance` for the remaining allowance before it offers an upload and shows how many
uploads are left; while none are, it disables the upload and says when the next one is possible. If ServerPackCreator
cannot reach its database, it refuses uploads with `503 Service Unavailable` rather than accepting them unchecked.

### Addresses, and running behind a reverse proxy

The limit counts the address the connection comes from, as the servlet container reports it. An IPv6 address counts as
its /64, the block one subscriber is usually given, so changing the second half of the address does not get around the
limit. An IPv4 address written as IPv6, such as `::ffff:203.0.113.7`, counts as the IPv4 address. A machine that reaches
ServerPackCreator over both IPv4 and IPv6 is counted once per protocol.

**Behind a reverse proxy, every connection comes from the proxy, so all users share one limit** unless the servlet
container is told to read the client's address from the proxy's headers. ServerPackCreator never reads
`X-Forwarded-For` itself, because anyone can send that header. Turn on the container's forwarded-header handling, which
reads it only from proxies it trusts:

```properties
server.request.header.forwarded.strategy=web-server
```

Tomcat then trusts proxies on loopback and private addresses: `server.tomcat.remoteip.internal-proxies`, by default
`10.0.0.0/8`, `192.168.0.0/16`, `172.16.0.0/12`, `169.254.0.0/16`, `100.64.0.0/10`, `127.0.0.0/8`, `::1/128`,
`fc00::/7` and `fe80::/10`. A proxy on any other address has to be added there. On a cloud platform Spring Boot
detects, such as Kubernetes, the handling is already on.

The webservice does not start with `server.request.header.forwarded.strategy=framework`, nor with the older
`server.forward-headers-strategy=framework`, and its log says why. That strategy reads the client's address from the
first `Forwarded` or `X-Forwarded-For` value without asking whether a proxy set it, so every client could choose the
address its uploads count against, escape a ban or the blacklist, or claim a whitelisted address, even behind a proxy
that replaces `X-Forwarded-For`.

**The proxy has to replace the `X-Forwarded-For` header a client sends, not pass it on.** Tomcat believes what a trusted
proxy puts there, so a header passed through lets any user choose the address their uploads count against, or get
another address banned. nginx passes the client's header on unchanged unless told otherwise. Where users connect to
nginx directly, add this beside the `proxy_pass` that serves ServerPackCreator:

```nginx
proxy_set_header X-Forwarded-For $remote_addr;
```

A `location` that sets any `proxy_set_header` of its own inherits none from the enclosing block, so keep the line with
the others. If nginx itself sits behind another proxy, use `$proxy_add_x_forwarded_for` instead, which adds the address
nginx sees to what that proxy sent, and make sure Tomcat trusts that proxy's address too.

To check the setup, upload once, then ask `GET /api/v2/modpacks/upload/allowance` three times: from the same machine,
from the same machine with a made-up `X-Forwarded-For` header, and from a machine on another network. Only the last
should show the full allowance.

Put the proxy's own address on the whitelist as well, so that a setup in which every upload arrives from the proxy cannot
get everyone banned at once; see [Whitelisting and Blacklisting Addresses](#whitelisting-and-blacklisting-addresses).

While the handling is off, the first upload that arrives from a loopback or private address logs a warning that all
users may share one limit. The Docker compose files in this repository run without a proxy. Docker usually passes each
client's own address through to the container, but its userland proxy and Docker Desktop connect from an internal
address instead; that warning says when this happens.

The list routes' `Link` headers are query-only references, such as `<?after=…&size=100>; rel="next"`, which a client
resolves against the URL it asked, so they hold behind a proxy that strips a path prefix. A proxy must pass the `Link`
header on: the web app follows it to read each list, and stops with an error, rather than show part of a list, when an
answer holds fewer rows than its `X-Total-Count` and has no `Link` header.

### Privacy

To enforce the limit, ServerPackCreator stores one record per accepted upload in the `uploadAdmission` collection: the
address it counted against (the full IPv4 address, or the IPv6 /64) and when the upload was accepted. Nothing else about
the upload is in it. A record is deleted an hour after the upload; MongoDB removes expired records about once a minute.
The records survive a restart and a reset, so neither hands out a fresh hour. While the limit is switched off, nothing
is recorded.

To lift someone's limit early, delete their records from the `uploadAdmission` collection, matching on `clientKey`.

## Limiting Generations

Anyone who can reach the webservice can ask it to generate a server pack from a stored modpack, and every generation
is a build on its one worker, so ServerPackCreator bounds them:

- **Ten requests per address in any hour.** A request counts from the moment it is accepted until it is an hour old,
  like an upload, and counts even when it is then refused, for example because that server pack already exists.
  Uploads and generation requests are counted apart, and neither uses the other's allowance.
- **Fifty builds queued or running.** A request that finds that many is refused before it counts against the address.
  A build an upload queues is never refused for this, but it takes a place.
- **A build is queued once.** A request for a modpack with a run configuration that is already queued or being
  generated is refused with `409 Conflict`, naming both ids. Once that build has ended, the same request is accepted
  again; if the build left a server pack, the request is answered with that pack instead.

| Property                                                                     | Default | Meaning                                                                                                                                  |
|------------------------------------------------------------------------------|---------|------------------------------------------------------------------------------------------------------------------------------------------|
| `de.griefed.serverpackcreator.spring.generation-ip-restriction.enabled`      | `true`  | `false` switches the per-address limit off. Any other value keeps it on and logs a warning. The queue's capacity holds either way.        |
| `de.griefed.serverpackcreator.spring.generation-ip-restriction.hourly-limit` | `10`    | How many generations one address may request in any hour. A value that is not a whole number of at least 1 falls back to `10` and logs a warning. |
| `de.griefed.serverpackcreator.spring.generation-queue.capacity`              | `50`    | How many builds may be queued or running at once. A value that is not a whole number of at least 1 falls back to `50` and logs a warning. |

Changes take effect on the next start. In the Docker image, the variables `SPC_GENERATION_IP_RESTRICTION_ENABLED`,
`SPC_GENERATION_IP_RESTRICTION_HOURLY_LIMIT` and `SPC_GENERATION_QUEUE_CAPACITY` set the three properties.

A request over the limit is refused before it is read, with `429 Too Many Requests`, a `Retry-After` header and a JSON
body whose `rejection` is `HOURLY_LIMIT` and whose `retryAfterSeconds` says when the next request is accepted. A request
that finds the queue full is refused with `503 Service Unavailable`, `Retry-After: 60` and `rejection` `QUEUE_FULL`. If
ServerPackCreator cannot reach its database, it refuses generation requests with `503` rather than accepting them
unchecked.

The address is the one uploads are counted by, so [Addresses, and running behind a reverse proxy](#addresses-and-running-behind-a-reverse-proxy)
applies unchanged: behind a reverse proxy, turn on the container's forwarded-header handling, or all users share one
limit. A banned or blacklisted address is refused before its request counts, as everywhere in the API: see
[Bans](#bans).

The limit keeps one record per accepted request in the `generationAdmission` collection, with the same content and
lifetime as an upload's record in `uploadAdmission`, and it too survives a restart and a reset. To lift someone's limit
early, delete their records there, matching on `clientKey`.

## Limiting Reads

ServerPackCreator limits uploads and generations itself, but not reads: the lists, the downloads and the statistics
answer every request at any rate. Each list request answers at most 100 rows through an index, so one request stays
cheap, but a client asking many times a second is still served. To bound that, limit `GET` requests in your reverse
proxy. With nginx, one bucket per client address, and writes left to ServerPackCreator's own limits:

```nginx
# In the http block. Only GET and HEAD get a key; nginx does not count a request whose key is empty.
map $request_method $spc_read_key {
    GET     $binary_remote_addr;
    HEAD    $binary_remote_addr;
    default "";
}
# 10 MB holds 80,000 to 160,000 addresses, depending on the platform.
limit_req_zone $spc_read_key zone=spc_reads:10m rate=10r/s;

server {
    location / {
        proxy_pass http://localhost:8080;
        proxy_set_header X-Forwarded-For $remote_addr;

        # A page load fetches a few dozen files at once, and a download manager asks for several ranges.
        limit_req zone=spc_reads burst=40 nodelay;
        limit_req_status 429;
    }
}
```

The rate and the burst are examples: choose them from your own traffic. See nginx's
[`limit_req`](https://nginx.org/en/docs/http/ngx_http_limit_req_module.html) documentation.

## Scanning Uploads

ServerPackCreator can have [ClamAV](https://www.clamav.net) scan every uploaded modpack before it stores anything of
it. The scan is **off** by default; set `de.griefed.serverpackcreator.spring.security.clamav.enabled=true` and point it
at a clamd that listens on TCP.

| Property                                                                     | Default     | Meaning                                                                                                     |
|------------------------------------------------------------------------------|-------------|-------------------------------------------------------------------------------------------------------------|
| `de.griefed.serverpackcreator.spring.security.clamav.enabled`                | `false`     | `true` scans every upload.                                                                                  |
| `de.griefed.serverpackcreator.spring.security.clamav.host`                   | `localhost` | The host clamd listens on.                                                                                  |
| `de.griefed.serverpackcreator.spring.security.clamav.port`                   | `3310`      | The TCP port clamd listens on.                                                                              |
| `de.griefed.serverpackcreator.spring.security.clamav.timeout-seconds`        | `900`       | How long one scan may take in total, the transfer included. Keep it above clamd's `MaxScanTime`.           |
| `de.griefed.serverpackcreator.spring.security.clamav.fail-open`              | `false`     | `true` stores uploads unscanned while clamd cannot be reached, instead of refusing them.                   |
| `de.griefed.serverpackcreator.spring.security.clamav.max-concurrent-scans`   | `10`        | How many uploads are scanned at once, `1` to `64`. Must not exceed clamd's `MaxThreads`.                    |
| `de.griefed.serverpackcreator.spring.quarantine.budget-mb` | `0` | How many MiB the uploads waiting for their scan may hold together; `0` sets no budget. |
| `de.griefed.serverpackcreator.spring.quarantine.free-space-floor-mb` | `5120` | How many MiB must stay free on the quarantine's disk once an upload has landed. |
| `de.griefed.serverpackcreator.spring.security.ban-uploader-ip`               | `true`      | `true` bars an address that uploaded a threat from uploading for 24 hours.                                  |

A switch that is neither `true` nor `false`, and a number outside its range, keep their default and log a warning.
Changes take effect on the next start. In the Docker image, the variables `SPC_SECURITY_CLAMAV_ENABLED`,
`SPC_SECURITY_CLAMAV_HOST`, `SPC_SECURITY_CLAMAV_PORT`, `SPC_SECURITY_CLAMAV_TIMEOUT_SECONDS`,
`SPC_SECURITY_CLAMAV_FAIL_OPEN`, `SPC_SECURITY_CLAMAV_MAX_CONCURRENT_SCANS`, `SPC_QUARANTINE_BUDGET_MB`,
`SPC_QUARANTINE_FREE_SPACE_FLOOR_MB` and `SPC_SECURITY_BAN_UPLOADER_IP` set them.

An upload is answered at once with `202`, its `uploadId` and a `Location` to follow its status at,
`GET /api/v2/modpacks/upload/{uploadId}`. The scan runs afterwards, as described under
[Scans take minutes](#scans-take-minutes), and the upload ends in one of five ways, which its status reports as its
`state` and its `answer`:

| Outcome                                                                      | State and answer                                      | Ban                       |
|------------------------------------------------------------------------------|-------------------------------------------------------|---------------------------|
| Clean                                                                        | `STORED`, stored and queued as before                 | No                        |
| A signature matched                                                          | `REFUSED`, discarded, `rejection` `THREAT`            | Yes, unless switched off  |
| Not scannable in full: too large, too deep, encrypted, any `Heuristics.*` name | `REFUSED`, `rejection` `NOT_SCANNABLE`                | No                        |
| clamd gave no answer: refused, timed out, anything else                      | `REFUSED`, `rejection` `SCANNER_UNAVAILABLE`          | No                        |
| clamd's verdict was cut off, or came whole in no shape clamd answers in      | `REFUSED`, `rejection` `SCANNER_UNAVAILABLE`          | No                        |

A threat's answer carries `bannedUntil` only when the address was banned, and never names the signature, which is logged
with the address at WARN instead. An upload that clamd could not be asked about is never reported as malicious. With
`fail-open` it is stored unscanned and a warning is logged, except when clamd had begun its verdict on the upload and
the verdict was cut off, or arrived in no shape clamd answers in, a trailing newline or a doubled space say: that
verdict may have named a threat, so the upload is refused even with `fail-open`. The scan runs after the cheap checks of
the upload's form and before a run configuration or the archive is stored, so a refused upload leaves nothing behind.

### Bans

While an address is banned, every request it makes to the API is refused before it is read, with `403`, `rejection`
`BANNED`, a `Retry-After` header and `bannedUntil`. That holds for uploads, generation requests, votes, downloads and
every read alike, and none of them uses an hourly allowance. Three things stay open:
- the upload allowance, `GET /api/v2/modpacks/upload/allowance`, which says until when the ban holds;
- an upload's progress, `GET /api/v2/modpacks/upload/{id}`, so the threat that caused the ban can still be read;
- CORS preflights, so a page on another origin can read the refusal that follows.

The web app itself still loads. Its upload form says until when uploads are paused, and its other pages report the
refusals. With bans on and the database out of reach, a request to the API is refused with `503` and `Retry-After: 60`
rather than let through unchecked. While bans are on, the check costs each request to the API from an address not on the
whitelist one lookup of its address in MongoDB, by an index; the three things left open above skip it, an upload's
progress among them. A ban lasts 24 hours from the threat; a second threat starts a new 24 hours. Bans are stored one
per address in the `uploadBan` collection and survive a restart and a reset. There is no admin page: **to lift a ban,
delete its document from the `uploadBan` collection**, matching on `clientKey`, which is the address as described under
[Limiting Uploads](#limiting-uploads). With `ban-uploader-ip=false`, no ban is created and none is enforced. An address
on the whitelist is never banned, and one on the blacklist is refused every request to the API for good: see
[Whitelisting and Blacklisting Addresses](#whitelisting-and-blacklisting-addresses).

To keep a ban, ServerPackCreator stores the address (the full IPv4 address, or the IPv6 /64) and when the ban ends, for
those 24 hours; MongoDB removes the document then.

### Running clamd

The Docker compose files in this repository carry an optional `clamav` service, started with the `clamav` profile:

```shell
docker compose --profile clamav up -d
```

Set `SPC_SECURITY_CLAMAV_ENABLED: true` for the `serverpackcreator` service; `SPC_SECURITY_CLAMAV_HOST` already names
the `clamav` service. The image is `clamav/clamav-debian`, pinned by digest, because the Alpine-based `clamav/clamav`
publishes no ARM64 image. clamd needs about 1 GB of memory with the full signature set, and on its first start a
little while to download the signatures into the `clamav-db` volume, which keeps them across restarts. Its health check
waits up to 15 minutes for that. Until clamd answers, uploads are refused as unavailable.

The service's `clamd.conf` is written into the compose file, beside the database's init script. Its limits decide what
an upload meets:

- **ClamAV cannot scan a file larger than 2 GB.** `StreamMaxLength` and `MaxFileSize` are `2000M`, so a larger upload,
  which the webservice otherwise accepts up to 5000 MB, is refused as not scannable.
- **A modpack is a great many files to ClamAV**, because it unpacks every jar and counts every class. One modpack of
  238 jars came to more than 100,000 files, so `MaxFiles` is raised to a million and `MaxScanSize` to `4000M`.
- **`MaxScanTime` is ten minutes**, and a scan that runs out of it is refused as not scannable.
- **`AlertExceedsMax` and `AlertEncrypted` are on**, so an upload that cannot be scanned in full, or is encrypted, is
  reported and refused rather than half-scanned.
- **`MaxThreads` is 10**; `max-concurrent-scans` must not exceed it. After the first scan clamd answers, ServerPackCreator
  asks clamd's `STATS` for its `MaxThreads` once and logs a warning when `max-concurrent-scans` is higher.

When you run your own clamd instead, it has to listen on TCP, and the same limits apply: clamd's defaults
(`StreamMaxLength` and `MaxFileSize` of 100M, `MaxFiles` of 10,000, `MaxScanTime` of two minutes) refuse most
modpacks.

### Scans take minutes

Scanning a modpack is slow: one of 214 MiB, 238 jars, took about five and a half minutes on one processor core. Larger
modpacks take proportionally longer and may run out of `MaxScanTime`. So the upload's request does not wait for its scan.
ServerPackCreator answers as soon as the upload has arrived and is in its `quarantine` directory, inside its home
directory, then scans it in the background and stores or refuses it. The web UI shows the upload as being checked and
says when it was stored, or why it was refused.

As many uploads are scanned at once as `max-concurrent-scans` allows, at most 64, and four times as many may wait their
turn in the quarantine; a value outside `1` to `64` is reported in the log, and the default of 10 applies instead.
An upload arriving beyond that is refused at once with `503`, `rejection` `SCANNER_UNAVAILABLE` and a
`Retry-After` header. One that would push the uploads waiting in the quarantine over `quarantine.budget-mb` (`0`, the
default, sets no budget) or leave less than `quarantine.free-space-floor-mb` free on its disk (5 GiB by default) is
refused the same way with `rejection` `QUARANTINE_FULL`, whether scanning is on or off: every upload waits in
`<home>/quarantine`, so the floor protects the disk ServerPackCreator's home is on.
What an upload came to stays available for an hour after it ended. A restart loses it, along
with any scan still running, and empties the quarantine, so such an upload has to be sent again.

**The default of 10 scans at once has not been measured on a production host, and it can be too many for yours.** A
scan keeps one processor core busy, and `MaxScanTime` counts wall-clock time, so scans beyond the cores clamd may use
slow each other down. On one core, with the full signature database, a scan read about 0.6 MiB per second, and two
scans at once each took twice as long as one alone: two 205 MiB packs scanned together both passed the ten minutes and
were refused as not scannable, although clean, and a 464 MiB pack passed them even alone. On a host with few cores, set
`max-concurrent-scans` to about the number of cores the clamav container may use. At that rate a pack above roughly
360 MiB (`600 s × 0.6 MiB/s`) is refused even with a core to itself, and one above roughly 180 MiB when two scans share
a core. `claude-docs/SCAN-CAPACITY.md`, in
ServerPackCreator's repository, describes how to measure a host and choose the value from it.

**Behind a reverse proxy, the proxy has to accept large uploads, and wait while ServerPackCreator takes one in.** nginx
refuses a request body over 1 MB by default. It also waits 60 seconds by default for ServerPackCreator's answer, which
comes once the upload is in the quarantine. For an upload of several gigabytes on a slow disk that can take longer, so
give it room in the `location` that proxies ServerPackCreator:

```nginx
location / {
    proxy_pass http://localhost:8080;
    proxy_set_header X-Forwarded-For $remote_addr;

    # Room for ServerPackCreator to put a large upload into its quarantine before it answers.
    # The virus scan runs afterwards, in the background, so it needs no room here.
    proxy_read_timeout 300s;

    # nginx refuses a request body over 1 MB by default. This matches spring.servlet.multipart.max-request-size.
    client_max_body_size 5000m;
}
```

The `proxy_set_header` line is the one the upload limit needs, explained under Limiting Uploads.

## Whitelisting and Blacklisting Addresses

Two lists decide about addresses up front. Both are empty by default.

| Property                                                    | Default | Meaning                                              |
|-------------------------------------------------------------|---------|------------------------------------------------------|
| `de.griefed.serverpackcreator.spring.security.ip-whitelist` | empty   | Addresses and ranges that are never banned.          |
| `de.griefed.serverpackcreator.spring.security.ip-blacklist` | empty   | Addresses and ranges refused every API request.      |

Each is a comma-separated list of IPv4 and IPv6 addresses and CIDR ranges:

```properties
de.griefed.serverpackcreator.spring.security.ip-whitelist=172.9.0.1,192.168.178.1,10.8.0.0/16
de.griefed.serverpackcreator.spring.security.ip-blacklist=80.234.0.0/16,2.95.255.126,2001:db8::/32
```

Changes take effect on the next start, which logs what both lists hold. In the Docker image, the variables
`SPC_SECURITY_IP_WHITELIST` and `SPC_SECURITY_IP_BLACKLIST` set them.

An address on the **whitelist** is never banned. A threat it uploads is still discarded, but its address is not paused,
and a ban stored for it earlier no longer holds it. Its uploads are still scanned and still count against the hourly
limit. **Behind a reverse proxy, put the proxy's own address on it**: whenever forwarded-header handling is off or
misconfigured, every request arrives from the proxy, and a single threat would otherwise shut everyone out of the API
for 24 hours.

An address on the **blacklist** is refused every request to the API, writes and reads alike, before it is read. The
answer is `403`, a `rejection` of `BLACKLISTED` and no `Retry-After`, since no wait changes that, and the request uses
none of the hourly allowances. The routes that stay open during a ban stay open for it too, and the web app itself still
loads and tells the address it may not upload. The blacklist holds whether or not the upload limit, the virus scan and
bans are switched on. To keep an address away from the web app as well, block it at your reverse proxy or firewall.

How an entry is read:

- An IPv4 address is written in full, such as `10.8.0.1`, and a range adds its prefix length, such as `10.8.0.0/16`. A
  shortened address such as `10.8` is not read, because Java would take it for `10.0.0.8`.
- An IPv6 entry is matched against the whole address: `2001:db8::1` is that one address, not the /64 its uploads count
  under for the limit. Write `2001:db8::/64` for the block.
- An IPv4 address written as IPv6, such as `::ffff:203.0.113.7`, is the IPv4 address.
- Host names are not resolved, so they are not entries.
- An entry that is neither an address nor a range is left out, and the start logs it with its property, without
  stopping: as an error on the blacklist, because the address it was meant to bar can still upload, and as a warning
  on the whitelist.
- A range with bits set past its prefix, such as `10.8.1.0/16`, is read without them, as `10.8.0.0/16`, with a warning.

When both lists hold an address, the narrower entry decides. With `10.8.0.0/16` whitelisted and `10.8.5.0/24`
blacklisted, `10.8.5.1` is blacklisted and `10.8.6.1` whitelisted; with `80.234.0.0/16` blacklisted and `80.234.1.2`
whitelisted, `80.234.1.2` may upload and the rest of the range may not. An entry that is on both lists counts as
blacklisted, with a warning.

The lists match the address the servlet container resolved for the connection. Behind a reverse proxy they see your
users' own addresses only while forwarded-header handling is on; see [Limiting Uploads](#limiting-uploads).

## Writes From Other Websites

A page on another website could make its visitors' browsers send your instance an upload, a generation request or a
vote, spending their addresses' upload and generation allowances and, with the scanner on, getting those addresses
banned from the whole API. So a `POST`
to `/api/v2/modpacks/upload`, `/api/v2/modpacks/generate` or `/api/v2/serverpacks/vote/…` that the browser marks
`Sec-Fetch-Site: cross-site` is refused before it is read, with `403` and `rejection` `CROSS_SITE`, and uses none of
the address's allowance. Nothing else changes:

- ServerPackCreator's own page sends `same-origin`, behind a reverse proxy too, and a page on another host of the same
  site sends `same-site`; both write as before.
- Reads stay open to every website.
- A client outside a browser sends no `Sec-Fetch-Site` and writes as before, under the upload limit and the bans.

The refusal needs HTTPS. A browser sends `Sec-Fetch-Site` only to a potentially trustworthy address, one served over
HTTPS or from `localhost`, as the W3C's [Fetch Metadata Request Headers](https://www.w3.org/TR/fetch-metadata/)
specify. Reached over plain HTTP, an instance receives no such header and refuses nothing. HTTPS that ends at a reverse
proxy in front of ServerPackCreator counts, since the browser sees an HTTPS address.

ServerPackCreator does not authenticate anyone. Who can reach an instance at all is up to its deployment: a firewall, a
reverse proxy or a VPN in front of it.

## Keeping Data

Running a server straight out of a generated server pack is normal, and it means that directory stops
being ServerPackCreator's: it fills up with a world, an `ops.json`, a `server.properties` you tuned.
Generating again over the top of it must not cost you any of that. Two settings decide what happens,
and **Update Server Packs** is the one you want.

### Updating Server Packs

Enable `Update Server Packs`. Nothing else needs changing -- it takes precedence over
`Overwrite Server Pack`, so you can leave that at its default.

![updating_server_packs](img/updating_server_packs.png)

From the commandline:

```properties
de.griefed.serverpackcreator.serverpack.update=true
```

An update is only possible where a previous run left its `manifest.json` behind, which is the record of
what ServerPackCreator produced. With that record in hand it:

- **removes** files the previous run produced which your modpack no longer contains, so a mod you
  dropped does not linger and a renamed mod jar does not end up in the pack twice,
- **refreshes** everything the modpack still contains,
- **leaves alone** everything the manifest never mentioned -- your world, your `ops.json`, your
  ban-lists, anything you added yourself,
- and **never touches a protected path**, even one it did produce.

Pruning happens *after* the new files are copied, so a generation that fails part-way leaves a server
pack you can still start a server from rather than a gutted one. A run that copies nothing at all is
treated as a broken run and prunes nothing.

#### Protected paths

`de.griefed.serverpackcreator.serverpack.update.protected` lists what an update must never delete or
overwrite, relative to the server pack. A directory covers everything inside it. The defaults are what
a Minecraft server writes into the directory it is started from, plus the two files you are most
likely to have edited by hand:

`world`, `world_nether`, `world_the_end`, `ops.json`, `whitelist.json`, `banned-players.json`,
`banned-ips.json`, `usercache.json`, `eula.txt`, `logs`, `crash-reports`, `server.properties`,
`variables.txt`

Your own entries are **added** to that list, never substituted for it, so you can widen the protection
but cannot accidentally leave your own world unprotected. If you do want a protected file regenerated,
either disable `Update Server Packs` for that run, or simply delete the file and let the next run write
it fresh.

Protection applies to a file that is **already there**. A first generation still ships a
`server.properties`, a `variables.txt` or a world included from your modpack; it is only updates over
the top of them that leave them be.

#### What ends up in the ZIP-archive

The archive of an updated server pack leaves out anything protected that ServerPackCreator did not
produce -- your world, your ban-lists, your `ops.json` -- so an archive you upload to Modrinth or
CurseForge does not carry your server's data with it. `server.properties`, `variables.txt` and the
start scripts *are* archived, because a server pack without them is not a server pack; note that means
an archive built from an updated pack carries **your** copies of those two files, so check them before
sharing it.

### Keeping data without updating

You can instead disable `Overwrite Server Pack` and leave `Update Server Packs` off. Nothing is then
deleted or overwritten at all, except scripts, icon and properties.

Be aware of what that costs: because nothing is ever refreshed or removed, a mod that changed version
between generations lands in the pack **beside** its older copy, and a server with two versions of the
same mod will not start. It also means any ZIP-archive generated this way may contain data which is not
allowed on platforms such as Modrinth or CurseForge. `Update Server Packs` exists precisely to keep your
data *and* converge on your modpack; prefer it.

**Make backups regardless.** No amount of care here replaces a copy of a world you would be sad to lose.

## Multiple Java Installations

If you manage multiple modpacks and they require different Java versions to run, then you can make use of ServerPackCreators
feature to use store paths to your Java installations. Changing the Miencraft version for your server pack will then update
the path to the Java installation in the Advanced-Section to reflect the required Java install.

Note: This path will not be present in the `variables.txt` in the ZIP-archive of your server pack, because the
archived copy is written without it on purpose. Two settings break that, and both for the same reason -- the
`variables.txt` that gets archived is then the one already sitting in the server pack rather than a freshly
written one: `Server Pack Overwrites` disabled, and `Update Server Packs` enabled, which protects `variables.txt`
from being rewritten at all. In either case check the archive before sharing it.

1. Add the paths to your Java executables with their corresponding Java version:

![java-settings](img/Javas-Setting.png)

2. Update your server packs Minecraft version:

![java-required](img/Javas-Required.png)

3. Check the Advanced-section and notice the updated Java path:

![java-updated](img/Javas-Updated.png)

## Log Files

ServerPackCreator writes `serverpackcreator.log`, and plugins write `plugins.log`, in the `logs` directory of its home,
whichever way it runs: GUI, command line or webservice. Each log is rolled over into `logs/archive` whenever
ServerPackCreator starts and whenever it reaches 50 MB, into an archive named after the date and time and an index,
such as `serverpackcreator.12-14-2026-10-30-1.log`. Each rollover deletes that log's archives older than 30 days. An
archive keeps the time its log was last written, so a log last written more than 30 days ago is archived at the next
start and deleted by that same rollover.
It touches nothing else in `logs/archive`, so copy an archive elsewhere to keep it longer.

This is the `log4j2.xml` ServerPackCreator ships. It writes that file into its home directory when none is there, and at
every start of a development or pre-release build. An installation of an earlier release keeps the file it has, and the
upgrade to 10.0.0 edits that file in place. Only the rolling of ServerPackCreator's two appenders, `ApplicationLogger`
and `PluginsLogger`, changes, and only where it is still one a release shipped:
- 6.0.0 to 7.2.7 rolled at 10 MB and kept five numbered archives, such as `serverpackcreator.log.1`;
- 7.2.8 to 9.x rolled only at a start, into date-named archives it never deleted.

Everything else in the file stays as it is. The first rollover afterwards deletes date-named archives older than 30
days, those 7.2.8 to 9.x left included. Numbered archives are not deleted.

An appender whose rolling was changed by hand is left as it is, and so is a file that is no well-formed XML, or one whose
rolling the upgrade could not move. The upgrade says so, in the GUI's migration messages and in `serverpackcreator.log`. To take the shipped configuration instead,
delete `log4j2.xml` from the home directory and start ServerPackCreator.

## Tips

1. You can save the currently selected server pack configuration by pressing CTRL + S.
2. You can open a new server pack configuration tab by pressing CTRL + T.
3. Identified a mod which crashes servers, and therefore only required on the clientside, but not on the server side i.e. in your server pack? Submit an Improvement Request on GitHub, with the name of the mod and the link to CurseForge / Modrinth!
4. ![tip4](img/tip4.png)<br>You can create server packs from zipped modpacks. Make sure all modpack contents are at the root of the ZIP-archive, and not bundled in a sub-folder inside the archive. Point the <i>Modpack Directory</i> setting of your server pack configuration at your ZIP-archive and set everything else according to your modpack. You still need to tell ServerPackCreator which directories or files to include, which Minecraft version, modloader and modloader version your modpack uses, though!
5. Want to tickle some more performance out of your server? Try out Aikars Flags! Check out <i>Advanced Settings -> Use Aikars Flags</i> which will add said Aikars Flags to your server packs <i>Run Arguments</i>. Generate your server pack and run your server to see whether it improved your servers performance!
6. Want to keep different versions of a server pack, generated from the same modpack? Take a look at <i>Server Pack Suffix</i> which will add said suffix to the generated server pack, allowing you to try out different settings for your server pack, without loosing previous generation. Suffixes like <i>Aikars_Flags</i>, <i>With_Blueprints</i>, <i>With_BlueMap</i> to give you an idea.
7. You can add server icons for quick selection by copying them to the server icon directory. In the menu at the top, click <i>View -> Open server-icon directory</i>. Any PNG-, JPG-, JPEG- and BMP-image added to said directory will be available in your server pack configs <i>Server Icon Quick select</i> dropdown. Select an image from said dropdown to quickly use it as your servers icon!
8. You can add server properties for quick selection by copying them to the server properties directory. In the menu at the top, click <i>View -> Open server-properties directory</i>. Any PROPERTIES-file added to said directory will be available in your server pack configs <i>Server Properties Quick select</i> dropdown. Select an entry from said dropdown to quickly use it as your servers properties-file!
9. ![tip4](img/tip9.png)<br>You can let ServerPackCreator scan your modpack-directory and try to automatically set the Minecraft version, modloader and modloader version, as well as some commonly used directories in servers. Hit the magnifying-glass-button on the right to your <i>Modpack Directory</i>-setting.
10. ![tip4](img/tip10.png)<br>You can let ServerPackCreator copy a file or directory to a customized destination in your server pack. Say you've got a folder <i>MyAwesomeStuff</i> in your modpack configured as the Source, filling <i>Destination</i> with, say, <i>AwesomeStuff</i> will copy the aforementioned <i>Source</i> to your specified Destination inside your server pack.<br>Inclusions which specify an explicit <i>Destination</i> are marked with a <i>D</i>.
11. You can filter files and directories from any <i>Source</i>-specification by providing a <i>Inclusion-Filter</i>. Any file or directory matching the Regex-expression you provided will be included in your server pack. To include everything from your specified <i>Source</i>, leave <i>Inclusion-Filter</i> empty.
12. You can filter files and directories from any <i>Source</i>-specification by providing an <i>Exclusion-Filter</i>. Any file or directory matching the Regex-expression you provided will be excluded from your server pack. If you leave Exclusion-Filter empty, no files or directories will be excluded from the specified Source.
13. Global exclusion-filters allow you to globally exclude files and directories from any source during the creation of your server pack. To specify a global exclusion-filter, add a new entry in your <i>Server-files</i>, leave <i>Source</i> empty, but fill <i>Exclusion-Filter</i> with a Regex-expression based on which files or directories should be excluded during the creation of your server pack. A global exclusion-filter will be marked with (E) in your Server-files list.
14. If ServerPackCreators default font size is too small for you, or the theme not to your liking, you can change these settings in <i>Settings -> Gui</i> to better fit your personal preferences.
15. Not sure if a clientside-only mod is included in the list of clientside-only mods in your server pack config? Click the aforementioned list and hit CTRL+F and search for it! Try searching for "advan" to highlight all entries which contain that text! You can perform text-searches like that in every textarea of ServerPackCreator. Searching textfields is not possible, though, so keep that in mind.
16. Need to replace some text in a textarea? Say, for example, you've got some JVM flags / run arguments you want to replace with something else? Click <i>Advanced Settings -> Run Arguments</i> and hit CTRL+R, then type in the text you want to replace as well as the text you want to place it with and hit <i>OK</i>. You can perform replace-actions like that in every textarea of ServerPackCreator. Replacing in textfields is not possible, though, so keep that in mind.
17. No longer need the currently selected server pack configuration? Close it by pressing CTRL+W!
18. You can save all currently opened server pack configurations, or in other words, all currently opened tabs with your server pack configurations, by pressing CTRL+SHIFT+S!
19. You can open the dialog to load a server pack configuration by pressing CTRL+L.
20. You can start a server pack generation for the currently selected config-tab by pressing CTRL+G.
21. Does your server crash, with a message like "Error: could not find or load main class @user_jvm_args.txt"? This is most likely because you are trying to run the server with an incompatible Java version. Java 8 is required to run Minecraft versions 1.12 through 1.17. Java 17 is required to run Minecraft version 1.18 and up.
22. ![tip4](img/tip22.png)<br>You can set a path to a Java executable or binary for every Java version from 8 upward.<br>If, for example, you've got modpacks which run Minecraft 1.12.2 and 1.19.2, you'll need Java 8 and Java 17.<br>Add an entry for version 8, then enter the path to the binary / executable.<br>The next time you load a server pack config, ServerPackCreator will automatically adjust the "SPC_JAVA_SPC" script placeholder accordingly.<br>Now, when you generate a server pack, the unzipped one will have the "JAVA" variable, inside variables.txt, point towards the Java installation the server pack requires to run.<br>The variables.txt inside the ZIP-archive, if you let ServerPackCreator create one, will still point to "java".<br>The benefit? You can immediately test your server pack, using the Java installation it requires. If everything works, you can distribute your server pack!
23. ![tip4](img/tip23.png)<br>Identified a clientside-only mod and want to exclude it from your server, or have you run into a false-positive with the clientside-mod exclusion and want to whitelist a mod to prevent exclusion? Select the part of the filename by which the mod can be identified, even when the version of the mod changes. Right-click and select either option which suits your need!<br>Usually it is enough to select the part of the mods filename which contains the name of the mod, without any version information. For example <b>connectedglass-</b> as demonstrated in the screenshot on the side. Not selecting the version has the benefit of ensuring future versions of the mod get excluded/whitelisted, too.

## Fun Stuff 

> This chapter contains some 'just for the heck of it'-things. Nothing in this chapter receives support and is merely
> intended to spark ideas, play around, and explore possibilites.
> 
> Do not use the stuff in this chapter unless you know what you are doing.
> 
> If something in this chapter doesn't work, has unintended side effects, causes trouble on your end, do not contact me.
> I can not and will not be held responsible for any damages caused by things in this chapter. The content of this chapter
> is provided AS IS, with no warranty, or guarantee.
>
{style="warning"}

### Self-extracting, self-contained script

> The `.bsx` idea comes from this guide: https://www.linuxjournal.com/node/1005818
>
> The build-script is Java, so a server pack can be wrapped on Linux, macOS **or** Windows. The
> artifacts it produces run on Linux and macOS (`.bsx`) and on Windows 10 1803 or newer (`.cmd`).
>
{style="note"}

> Scripts like the one this section produces make it harder for platforms like CurseForge or Modrinth to scan for
> and detect malware. It is a security risk worth considering.
>
{style="warning"}

It's possible to store the contents of your server pack inside a script which, upon execution, will extract itself,
and therefore the contents of the server pack, to a sub-directory in your users home-directory and then immediately
start the server.

So instead of shipping/sending a ZIP-file to CurseForge, Modrinth, your friends, you can send them a script and tell them
to simply run it.

Two artifacts come out of one build, and they carry a byte-identical archive:

| Artifact    | Runs on                    | Extracts to                          | Then runs   |
|-------------|----------------------------|--------------------------------------|-------------|
| `<pack>.bsx`| Linux, macOS, any POSIX sh | `$HOME/mc-servers/<pack>`            | `start.sh`  |
| `<pack>.cmd`| Windows 10 1803 and newer  | `%USERPROFILE%\mc-servers\<pack>`    | `start.bat` |

#### What you need

A JDK 11 or newer, and three jars from Maven Central. `commons-io` and `commons-lang3` are **not**
optional extras — `TarArchiveOutputStream` and `TarArchiveEntry` import them directly, and leaving
them off the classpath fails with a `NoClassDefFoundError` on the first file the builder archives.

```bash
curl -LO https://repo1.maven.org/maven2/org/apache/commons/commons-compress/1.28.0/commons-compress-1.28.0.jar
curl -LO https://repo1.maven.org/maven2/commons-io/commons-io/2.20.0/commons-io-2.20.0.jar
curl -LO https://repo1.maven.org/maven2/org/apache/commons/commons-lang3/3.18.0/commons-lang3-3.18.0.jar
```

Why a TAR and not the ZIP ServerPackCreator already makes: `tar` is built into Linux, into macOS, and
into Windows since 10 1803, so one archive format serves all three stubs with nothing to install. The
JDK can gzip on its own but cannot write TAR, which is what the one dependency is for.

#### build-script

Save this as `SelfExtract.java` in your `server-packs` directory, beside the three jars.

```java
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Wraps a ServerPackCreator server pack in a self-extracting script - one for Linux and macOS, one
 * for Windows - from any operating system with a JDK 11 or newer.
 *
 * Needs three jars from Maven Central. commons-io and commons-lang3 are not optional extras:
 * TarArchiveOutputStream and TarArchiveEntry import them directly, and without them the build dies
 * with a NoClassDefFoundError on the first archive entry.
 *
 *   java -cp "commons-compress-1.28.0.jar:commons-io-2.20.0.jar:commons-lang3-3.18.0.jar" \
 *        SelfExtract.java <serverPackDirectory>
 *
 * On Windows the classpath separator is a semicolon rather than a colon.
 */
public final class SelfExtract {

    /**
     * The placeholder the payload's byte offset is written into.
     *
     * Deliberately not a number: a stub that somehow escaped substitution then fails loudly on
     * `tail -c +SPC_ARCHIVE_OFFSET` instead of quietly seeking to the wrong place.
     */
    private static final String OFFSET_PLACEHOLDER = "SPC_ARCHIVE_OFFSET";

    /** What the stubs call the pack; also the folder the server is installed into. */
    private static final String NAME_PLACEHOLDER = "SPC_PACK_NAME";

    public static void main(String[] args) throws IOException {
        if (args.length < 1) {
            System.err.println("usage: java -cp <the three jars> SelfExtract.java <serverPackDirectory>");
            System.exit(2);
        }
        Path pack = Paths.get(args[0]).toAbsolutePath().normalize();
        requireServerPack(pack);

        String name = sanitise(pack.getFileName().toString());
        Path payload = Files.createTempFile("spc-selfextract-", ".tar.gz");
        try {
            long packed = writeTarGz(pack, payload);
            System.out.printf(Locale.ROOT, "packed %s into %,d bytes%n", pack.getFileName(), packed);

            Path bsx = pack.resolveSibling(name + ".bsx");
            Path cmd = pack.resolveSibling(name + ".cmd");
            writeArtifact(bsx, shellStub(name), payload);
            writeArtifact(cmd, batchStub(name), payload);
            makeExecutable(bsx);

            System.out.println("created " + bsx);
            System.out.println("created " + cmd);
        } finally {
            Files.deleteIfExists(payload);
        }
    }

    /**
     * Refuse anything that is not a generated server pack, rather than building an artifact that
     * fails at the recipient's end.
     */
    private static void requireServerPack(Path pack) throws IOException {
        if (!Files.isDirectory(pack)) {
            throw new IllegalArgumentException(pack + " is not a directory");
        }
        if (!Files.isRegularFile(pack.resolve("start.sh")) && !Files.isRegularFile(pack.resolve("start.bat"))) {
            throw new IllegalArgumentException(pack + " carries no start.sh and no start.bat - is it a server pack?");
        }
        refuseSymbolicLinks(pack);
    }

    /**
     * Refuse a pack containing symbolic links rather than quietly resolving them.
     *
     * Windows cannot recreate one without Developer Mode, and a link pointing outside the pack would
     * let extraction write outside the destination directory - which is a vulnerability, not a
     * packaging quirk.
     */
    private static void refuseSymbolicLinks(Path pack) throws IOException {
        List<Path> links;
        try (Stream<Path> walk = Files.walk(pack)) {
            links = walk.filter(Files::isSymbolicLink).collect(Collectors.toList());
        }
        if (!links.isEmpty()) {
            links.forEach(link -> System.err.println("symbolic link: " + link));
            throw new IllegalArgumentException("the server pack contains symbolic links (listed above) - "
                    + "replace them with the files they point at and build again");
        }
    }

    /**
     * Reduce a folder name to characters both a POSIX shell and cmd.exe can carry without quoting
     * games, so neither stub has to escape anything.
     */
    private static String sanitise(String name) {
        String cleaned = name.replaceAll("[^A-Za-z0-9._+-]", "_");
        return cleaned.isEmpty() ? "server-pack" : cleaned;
    }

    /**
     * Write the pack's contents - not the pack folder itself - as a gzipped tar, and return its size.
     *
     * Everything is streamed: a server pack is routinely gigabytes, and none of it is ever held in
     * memory.
     */
    private static long writeTarGz(Path pack, Path destination) throws IOException {
        try (OutputStream out = Files.newOutputStream(destination);
             BufferedOutputStream buffered = new BufferedOutputStream(out, 1 << 16);
             GzipCompressorOutputStream gzip = new GzipCompressorOutputStream(buffered);
             TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            // Server pack paths can pass the 100-character ustar limit, and the default mode throws
            // on the first one. GNU 'L' headers are read by GNU tar, by libarchive (macOS, Windows)
            // and by busybox alike.
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_GNU);
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX);

            List<Path> entries;
            try (Stream<Path> walk = Files.walk(pack)) {
                entries = walk.filter(path -> !path.equals(pack)).sorted(Comparator.naturalOrder()).collect(Collectors.toList());
            }
            for (Path path : entries) {
                boolean directory = Files.isDirectory(path);
                String relative = relativeName(pack, path, directory);
                // Built from the name rather than from the File: the File constructor also copies
                // creation time and ownership, which become pax extension headers GNU tar then warns
                // about on every extraction ("Ignoring unknown extended header keyword
                // LIBARCHIVE.creationtime"). Nothing here needs them.
                TarArchiveEntry entry = new TarArchiveEntry(relative);
                entry.setSize(directory ? 0L : Files.size(path));
                entry.setLastModifiedTime(Files.getLastModifiedTime(path));
                entry.setMode(modeFor(relative, directory));
                entry.setUserId(0);
                entry.setGroupId(0);
                entry.setUserName("");
                entry.setGroupName("");
                tar.putArchiveEntry(entry);
                if (!directory) {
                    Files.copy(path, tar);
                }
                tar.closeArchiveEntry();
            }
        }
        return Files.size(destination);
    }

    /**
     * Decide an entry's permissions outright, because nothing else will.
     *
     * Commons Compress does not read permission bits off disk on *any* platform - it assigns its own
     * defaults - and Windows has none to read in the first place. On top of that the bits
     * ServerPackCreator itself sets are owner-only (0544, from `File.setExecutable(true)`), so a pack
     * extracted by anyone but the account that built it would arrive with a start script nobody may
     * run. This line is what makes the extracted pack usable, on every host.
     */
    private static int modeFor(String relative, boolean directory) {
        if (directory) {
            return 0755;
        }
        String fileName = relative.substring(relative.lastIndexOf('/') + 1);
        boolean runnable = fileName.startsWith("start.") || fileName.startsWith("install_java.");
        return runnable ? 0755 : 0644;
    }

    /**
     * Write stub + payload, with the payload's byte offset substituted into the stub first.
     *
     * The stub goes out as bytes with LF endings and no BOM. A CRLF here is the single most likely
     * way a Windows-built .bsx fails: "#!/bin/sh\r" names an interpreter that does not exist.
     */
    private static void writeArtifact(Path artifact, String stub, Path payload) throws IOException {
        if (countOccurrences(stub, OFFSET_PLACEHOLDER) != 1) {
            throw new IllegalStateException("the stub must carry the offset placeholder exactly once");
        }
        byte[] header = substituteOffset(stub);

        try (OutputStream out = Files.newOutputStream(artifact);
             BufferedOutputStream buffered = new BufferedOutputStream(out, 1 << 16)) {
            buffered.write(header);
            Files.copy(payload, buffered);
        }
    }

    /**
     * Substitute the payload's byte offset into the stub, which is circular: the offset is the
     * stub's own length plus one, and writing a longer number makes the stub longer.
     *
     * Settled by iterating rather than by padding the number to a fixed width. Padding looks
     * tidier and does not work: BSD tail, which is what macOS ships, rejects a zero-padded count
     * outright with "illegal offset -- +000000000639". Each round can only add digits, never
     * remove them, so this converges in one or two.
     */
    private static byte[] substituteOffset(String stub) {
        String offset = "1";
        for (int attempt = 0; attempt < 8; attempt++) {
            byte[] candidate = stub.replace(OFFSET_PLACEHOLDER, offset).getBytes(StandardCharsets.UTF_8);
            // +1 because this is a 1-based byte position: `tail -c +N` counts from one, and the
            // Windows stub subtracts the one for its 0-based Seek. One number serves both stubs.
            String next = Long.toString(candidate.length + 1);
            if (next.equals(offset)) {
                return candidate;
            }
            offset = next;
        }
        throw new IllegalStateException("the payload offset did not settle");
    }

    /**
     * The entry's name inside the archive, built element by element.
     *
     * Not `relativize(...).toString()`: on Windows that yields backslashes, which are legal filename
     * characters in tar and would arrive on Linux as one file with slashes in its name.
     */
    private static String relativeName(Path pack, Path path, boolean directory) {
        StringBuilder name = new StringBuilder();
        for (Path element : pack.relativize(path)) {
            if (name.length() > 0) {
                name.append('/');
            }
            name.append(element.toString());
        }
        return directory ? name.append('/').toString() : name.toString();
    }

    /** How often [needle] occurs in [haystack]; the stub's offset placeholder must occur once. */
    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + needle.length())) {
            count++;
        }
        return count;
    }

    /**
     * Set the executable bit where the filesystem has one, and say so where it does not.
     *
     * Windows has no POSIX view, so a .bsx built there arrives without the bit and the recipient has
     * to set it. Saying that is better than pretending it was done.
     */
    private static void makeExecutable(Path artifact) {
        if (Files.getFileAttributeView(artifact, PosixFileAttributeView.class) == null) {
            System.out.println("note: this filesystem has no executable bit - tell the recipient to run "
                    + "`chmod +x " + artifact.getFileName() + "` before running it");
            return;
        }
        if (!artifact.toFile().setExecutable(true, false)) {
            System.out.println("note: could not set the executable bit on " + artifact.getFileName());
        }
    }

    /** The Linux/macOS stub: seek past itself, unpack into the destination, start the server. */
    private static String shellStub(String name) {
        return String.join("\n",
                "#!/bin/sh",
                "# Self-extracting ServerPackCreator server pack.",
                "# Everything below the marker at the end of this file is a gzipped tar archive.",
                "set -eu",
                "OFFSET=" + OFFSET_PLACEHOLDER,
                "NAME=" + NAME_PLACEHOLDER,
                "DEST=\"${SPC_TARGET:-$HOME/mc-servers/$NAME}\"",
                "if [ -e \"$DEST\" ]; then",
                "  echo \"$DEST already exists - refusing to overwrite it.\"",
                "  echo \"Set SPC_TARGET to install somewhere else, or move the old server pack away.\"",
                "  exit 1",
                "fi",
                "echo \"Extracting $NAME to $DEST\"",
                "mkdir -p \"$DEST\"",
                "tail -c +$OFFSET \"$0\" | tar -xzf - -C \"$DEST\"",
                "chmod 0755 \"$DEST\"/start.* \"$DEST\"/install_java.* 2>/dev/null || true",
                "cd \"$DEST\"",
                "exec ./start.sh",
                "exit 0",
                "# __ARCHIVE_BELOW__",
                "").replace(NAME_PLACEHOLDER, name);
    }

    /**
     * The Windows stub: hand cmd.exe's job to PowerShell, which can seek.
     *
     * Strictly linear, and it ends at EXIT /B before the payload: gzip output is full of null bytes,
     * and a batch file with runs of unseparated nulls breaks `goto` label resolution, so there is no
     * `goto` and no label anywhere above the archive. State reaches PowerShell through environment
     * variables rather than through the -Command string, because %~f0 may contain spaces, ampersands
     * and parentheses, and the PowerShell itself carries no double quote and no percent sign - both
     * would end, or be eaten by, cmd's own parsing of that argument.
     */
    private static String batchStub(String name) {
        String powershell = String.join(" ",
                "$ErrorActionPreference = 'Stop';",
                "$sfx = $env:SPC_SFX;",
                "$offset = [int64]::Parse($env:SPC_OFFSET);",
                "$dest = Join-Path $env:USERPROFILE (Join-Path 'mc-servers' $env:SPC_NAME);",
                "if (Test-Path -LiteralPath $dest) { Write-Host ($dest + ' already exists - refusing to overwrite it.'); exit 1 };",
                "$tar = Get-Command tar.exe -ErrorAction SilentlyContinue;",
                "if ($null -eq $tar) { Write-Host 'tar.exe was not found - Windows 10 1803 or newer is required.'; exit 1 };",
                "Write-Host ('Extracting ' + $env:SPC_NAME + ' to ' + $dest);",
                "New-Item -ItemType Directory -Path $dest -Force | Out-Null;",
                "$tmp = Join-Path $env:TEMP ($env:SPC_NAME + '.tar.gz');",
                // FileShare ReadWrite, not OpenRead: cmd.exe still holds this very file open while the
                // batch part is running, and a Read-only share would be denied.
                "$in = [System.IO.File]::Open($sfx, 'Open', 'Read', 'ReadWrite');",
                "try { [void]$in.Seek($offset - 1, 'Begin');",
                "$out = [System.IO.File]::Create($tmp);",
                "try { $in.CopyTo($out, 1048576) } finally { $out.Dispose() } } finally { $in.Dispose() };",
                "& $tar.Source -x -z -f $tmp -C $dest;",
                "$code = $LASTEXITCODE;",
                "Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue;",
                "if ($code -ne 0) { Write-Host ('Extraction failed, exit code ' + $code + '. Incomplete files are in ' + $dest); exit $code };",
                "Write-Host ('Starting the server in ' + $dest);",
                "Set-Location -LiteralPath $dest;",
                "& (Join-Path $dest 'start.bat');",
                "exit $LASTEXITCODE");
        return String.join("\r\n",
                "@ECHO OFF",
                ":: Self-extracting ServerPackCreator server pack.",
                ":: Everything below the marker at the end of this file is a gzipped tar archive.",
                "SETLOCAL",
                "SET \"SPC_SFX=%~f0\"",
                "SET \"SPC_OFFSET=" + OFFSET_PLACEHOLDER + "\"",
                "SET \"SPC_NAME=" + NAME_PLACEHOLDER + "\"",
                "PowerShell -NoProfile -ExecutionPolicy Bypass -Command \"" + powershell + "\"",
                // One line, because %SPC_EXIT% is substituted before ENDLOCAL discards it. Split in
                // two and the batch always reports success, whatever happened.
                "SET \"SPC_EXIT=%ERRORLEVEL%\"",
                "ENDLOCAL & EXIT /B %SPC_EXIT%",
                ":: __ARCHIVE_BELOW__",
                "").replace(NAME_PLACEHOLDER, name);
    }
}
```

#### How To

Run it against the server pack you want to wrap:

```bash
# Linux, macOS
java -cp "commons-compress-1.28.0.jar:commons-io-2.20.0.jar:commons-lang3-3.18.0.jar" \
     SelfExtract.java All_the_Mods_9_-_ATM9
```

```bash
:: Windows - note the semicolons
java -cp "commons-compress-1.28.0.jar;commons-io-2.20.0.jar;commons-lang3-3.18.0.jar" ^
     SelfExtract.java All_the_Mods_9_-_ATM9
```

Depending on the size of your server pack, this may take a while. When it finishes you have
`All_the_Mods_9_-_ATM9.bsx` and `All_the_Mods_9_-_ATM9.cmd` beside the folder, each roughly the size
of the server pack.

Copy the one your recipient needs to some other directory and run it: `./All_the_Mods_9_-_ATM9.bsx`,
or double-click the `.cmd`. It extracts into `mc-servers/All_the_Mods_9_-_ATM9` inside the users home
directory, makes the start scripts executable, changes into that directory and starts the server.

Set `SPC_TARGET` to install somewhere else: `SPC_TARGET=/srv/atm9 ./All_the_Mods_9_-_ATM9.bsx`.

Neither script will overwrite an existing destination. That is deliberate — after the first run the
destination contains a server, and a server contains a `world`.

> Step 1. Build script
> Step 2. Copy script
> Step 3. Run script
> Step 4. ???
> Step 5. Server

#### What the .bsx looks like

The builder writes this ahead of the archive. The `OFFSET` is where the payload begins, counted in
bytes from one, which is what `tail -c +N` wants.

```bash
#!/bin/sh
# Self-extracting ServerPackCreator server pack.
# Everything below the marker at the end of this file is a gzipped tar archive.
set -eu
OFFSET=630
NAME=All_the_Mods_9_-_ATM9
DEST="${SPC_TARGET:-$HOME/mc-servers/$NAME}"
if [ -e "$DEST" ]; then
  echo "$DEST already exists - refusing to overwrite it."
  echo "Set SPC_TARGET to install somewhere else, or move the old server pack away."
  exit 1
fi
echo "Extracting $NAME to $DEST"
mkdir -p "$DEST"
tail -c +$OFFSET "$0" | tar -xzf - -C "$DEST"
chmod 0755 "$DEST"/start.* "$DEST"/install_java.* 2>/dev/null || true
cd "$DEST"
exec ./start.sh
exit 0
# __ARCHIVE_BELOW__
```

Three details in there are load-bearing:

- **`tail -c +$OFFSET`, not `awk` and `tail -n+N`.** A byte offset is one seek. Counting *lines*
  means scanning the whole multi-gigabyte payload, and gzip output contains newline bytes, so a
  payload could in principle carry the marker line and be found instead of it.
- **The `chmod` is not belt-and-braces.** Commons Compress does not read permission bits off disk on
  any platform, and Windows has none to read in the first place, so the archive carries whatever
  modes the builder decided. It decides 0755 for the start scripts — and this line repeats it, because
  a broken permission is the difference between a server and a `Permission denied`.
- **`exec ./start.sh`** hands the terminal and the signals to the server, so Ctrl+C reaches the JVM
  rather than a wrapper that is no longer interesting.

#### What the .cmd looks like

```bash
@ECHO OFF
:: Self-extracting ServerPackCreator server pack.
:: Everything below the marker at the end of this file is a gzipped tar archive.
SETLOCAL
SET "SPC_SFX=%~f0"
SET "SPC_OFFSET=1631"
SET "SPC_NAME=All_the_Mods_9_-_ATM9"
PowerShell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference = 'Stop'; $sfx = $env:SPC_SFX; $offset = [int64]::Parse($env:SPC_OFFSET); $dest = Join-Path $env:USERPROFILE (Join-Path 'mc-servers' $env:SPC_NAME); if (Test-Path -LiteralPath $dest) { Write-Host ($dest + ' already exists - refusing to overwrite it.'); exit 1 }; $tar = Get-Command tar.exe -ErrorAction SilentlyContinue; if ($null -eq $tar) { Write-Host 'tar.exe was not found - Windows 10 1803 or newer is required.'; exit 1 }; Write-Host ('Extracting ' + $env:SPC_NAME + ' to ' + $dest); New-Item -ItemType Directory -Path $dest -Force | Out-Null; $tmp = Join-Path $env:TEMP ($env:SPC_NAME + '.tar.gz'); $in = [System.IO.File]::Open($sfx, 'Open', 'Read', 'ReadWrite'); try { [void]$in.Seek($offset - 1, 'Begin'); $out = [System.IO.File]::Create($tmp); try { $in.CopyTo($out, 1048576) } finally { $out.Dispose() } } finally { $in.Dispose() }; & $tar.Source -x -z -f $tmp -C $dest; $code = $LASTEXITCODE; Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue; if ($code -ne 0) { Write-Host ('Extraction failed, exit code ' + $code + '. Incomplete files are in ' + $dest); exit $code }; Write-Host ('Starting the server in ' + $dest); Set-Location -LiteralPath $dest; & (Join-Path $dest 'start.bat'); exit $LASTEXITCODE"
SET "SPC_EXIT=%ERRORLEVEL%"
ENDLOCAL & EXIT /B %SPC_EXIT%
:: __ARCHIVE_BELOW__
```

cmd.exe cannot seek, so PowerShell does the work — the same way the generated `start.bat` already
runs `start.ps1`, with `-ExecutionPolicy Bypass`, because a `.ps1` on its own would be blocked. The
rules that keep this file working, all of which are easy to break by "tidying" it:

- **No `goto`, no labels.** cmd.exe resolves a label by scanning the file, and gzip output is full of
  null bytes it cannot scan across. Everything runs forward, once, and `EXIT /B` ends the batch before
  the payload is ever reached.
- **No `"`, no `%`, no `!` inside the `-Command` string.** A double quote ends cmd's quoted argument
  and turns the rest of the line into cmd operators; a `%` is substituted before PowerShell sees it;
  a `!` is eaten when delayed expansion is on. Every string in that one-liner is single-quoted.
- **The path to the script travels in an environment variable.** `%~f0` can contain spaces,
  ampersands and parentheses; pasting it into the PowerShell text is the first thing that breaks.
- **`[System.IO.File]::Open(..., 'Read', 'ReadWrite')`, not `OpenRead`.** cmd.exe still holds the
  running `.cmd` open, and the read-only share `OpenRead` asks for would be denied.
- **`SET "SPC_EXIT=%ERRORLEVEL%"` then `ENDLOCAL & EXIT /B %SPC_EXIT%` on one line**, because
  `%SPC_EXIT%` is substituted before `ENDLOCAL` discards it. Split them and the batch always reports
  success, whatever happened.

#### Caveats

> **`tar.exe` needs Windows 10 1803 or newer.** The `.cmd` extracts with the `tar.exe` Microsoft
> ships in Windows (libarchive), which arrived in build 17063. Older Windows stops with a message
> rather than a half-extracted folder.
>
{style="note"}

> **Downloaded scripts are treated as hostile, and rightly so.** Windows attaches a Mark-of-the-Web to
> anything a browser wrote, so expect a SmartScreen prompt and possibly *Properties → Unblock*. On
> Linux and macOS the executable bit does not survive a download either: `chmod +x <pack>.bsx`, or run
> it as `sh <pack>.bsx`. A `.bsx` built on Windows never had the bit in the first place, and the
> builder says so when it writes one.
>
{style="warning"}

> **Disk space.** The `.bsx` pipes straight into the destination and needs room for the extracted pack
> and nothing more. The `.cmd` needs the compressed payload in `%TEMP%` *and* the extracted pack,
> because `tar.exe` cannot be handed the middle of a file.
>
{style="note"}

> **Symbolic links are refused.** Windows cannot recreate one without Developer Mode, and a link
> pointing out of the pack would let extraction write outside the destination. Replace them with the
> files they point at.
>
{style="note"}

#### Verifying one yourself

Worth doing once on your own pack, because every one of these either works byte-exactly or not at all:

```bash
# the payload must start exactly at the offset the stub names
OFFSET=$(grep -a -m1 '^OFFSET=' pack.bsx | cut -d= -f2)
tail -c +$OFFSET pack.bsx | gzip -t && echo "offset is correct"

# the stub must be LF-only - a CRLF shebang is an interpreter that does not exist
head -c $((OFFSET-1)) pack.bsx | tr -dc '\r' | wc -c        # must print 0

# the start scripts must be 0755, and long paths must have survived
tail -c +$OFFSET pack.bsx | tar -tvzf - | grep start.sh

# both artifacts must carry the same archive
cmp <(tail -c +$OFFSET pack.bsx) <(tail -c +$CMD_OFFSET pack.cmd)
```

Then run it into a throwaway directory, and run it a second time to see it refuse:

```bash
SPC_TARGET=/tmp/spc-test ./pack.bsx
SPC_TARGET=/tmp/spc-test ./pack.bsx     # "already exists - refusing to overwrite it."
```

##

</topic>