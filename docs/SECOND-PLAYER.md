# For the second player

You need an Apple Silicon Mac (M1 or later, or a MacBook Neo), macOS 15 or later, the Modrinth App and your own Minecraft account. This is an experimental build. It has not run on a MacBook Neo yet.

## 1. Send us your current setup first

In the Modrinth App, right-click your current profile and choose **Open folder**. Send these if they exist:

- `options.txt`
- `optionsshaders.txt`
- `config/iris.properties`
- every `.txt` file directly inside `shaderpacks`
- the names of the files in `mods`, `shaderpacks` and `resourcepacks` (a screenshot is fine)

Also tell us your Mac model, its memory and your macOS version (Apple menu, About This Mac).

Do not send `saves`, `logs`, `screenshots`, `servers.dat`, or the whole folder. They can contain names, addresses and account details.

## 2. Install

1. Leave your current profile alone. The new one sits beside it.
2. In the Modrinth App choose **Create new instance**, then **Import from file**, and pick the `.mrpack` we sent.
3. The app will warn about a file it does not recognise. It should name only `metality-mc26.4.1-….jar`, which is our mod. If it names anything else, stop and tell us.
4. Press **Play**. The first start takes longer because it builds the shader pack.
5. To bring your own settings across, close the game and copy your old `options.txt` and the shader `.txt` file into the same places in the new profile. The shader file must be named `ComplementaryUnbound_r5.10.1 + EuphoriaPatches_1.11.8.txt`.

Do not add Iris or Sodium to this profile. The game will refuse to start. Take that mod out again, even if the message suggests replacing Metality.

If you see "Shader pack not found", follow the message on screen. The game still works without shaders.

FullBright is installed but switched off, because it changes how the shaders look.

## 3. The five-minute test

1. Plug in the charger. Close other apps. Join the world and stand somewhere with a view.
2. Press T, type `/metality check` and press Return.
3. Follow the line at the bottom of the screen: wait, stand still, look around, then move. Keep the game in front.
4. Send us `metality-check.txt` from the profile folder.

The file lists your Mac model, memory, macOS version, graphics chip, mod versions, video and shader settings, frame times, memory use and heat level. It contains no names, world, position, chat or addresses. Open it and read it before you send it.

Run it a second time on battery if you can.

## 4. Update

We will send a new `.mrpack`. Import it as another new profile, then copy across `options.txt` and the shader files from `shaderpacks` ending in `.txt` and `.properties`. Keep the old profile until you are happy.

## 5. Go back

Close the game and play your old profile. Nothing in it was changed. When you no longer want the new one, delete that profile in the Modrinth App. This also deletes any single-player worlds you made in it.
