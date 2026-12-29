# Install, check and go back

The new setup is a separate profile. Your current profile stays as it is, beside it.

You need an Apple Silicon Mac with macOS 15 or later, and the Modrinth App with your Minecraft account signed in.

## Which pack

| Your Mac | File |
| --- | --- |
| The bigger Mac | `Metality-Unbound-….mrpack` (Normal) |
| MacBook Neo | `Metality-Unbound-Performance-….mrpack` |

Both packs draw far land with Distant Horizons. Performance trades some detail for speed: the picture is drawn at 67% size and scaled up, far land is simpler, shadows reach less far, and shadows, light shafts and reflections are simpler. It is also the better choice on a bigger Mac if you want more frames. Nobody has run either pack on a MacBook Neo yet, so we do not know how well it will run. If it runs badly, [go back](#go-back-under-a-minute) to your old profile.

The two packs make separate profiles, so you can have both.

## Before you start: one setting

In the Modrinth App, open **Settings**, then **Syncing**, and look at **Sync game settings**.

- **Player one** (the Mac this was built on): it was off on 29 December. Check that it still is.
- **Player two**: if it is off, carry on. If it is on, right-click your current profile, choose **Open folder** and copy `options.txt` to your Desktop. Then turn the setting off. If you leave it on, the two profiles share their game settings.

## Install

1. Click **Create new instance**, then **Upload a modpack**, and pick the `.mrpack` file you were given. Do not add it to a profile you already have.
2. A warning lists files it does not recognise. It should name only `metality-mc26.4.1-….jar`. Choose **Install anyway**. If it names anything else, choose **Don't install** and tell us. We have not tested "Sandbox and install".
3. **Only on a Mac with 8 GB of memory:** open the new profile's settings, then **Java and memory**, turn on custom memory and set it to about 2560 MB. The whole game then uses nearly 5 GB, so close other apps. A Mac with 16 GB or more needs no change. (Apple menu, then About This Mac, shows the memory.) With this value the Performance pack, far land included, held about 60 frames a second for four minutes in one view, but on the bigger Mac. Nobody has tried a small one yet.

## First start

1. Press **Play** on the new profile. The first start is slower, because the game builds the shader pack.
2. If Minecraft shows its welcome screen, click **Continue**.
3. For the server, click **Multiplayer**, then **Add Server**, and type the address. Your old server list is not copied.

## Check it worked

1. The sky, water and shadows look like shaders, not plain Minecraft.
2. Press F3. The text includes **Metality Metal**. Press F3 again to hide it.

If the picture looks wrong, press K to turn the shaders off and K again to turn them on. If you see "Shader pack not found", quit and press **Play** once more.

## Go back (under a minute)

1. Quit the game.
2. Press **Play** on your old profile.

That is all. You do not need to remove anything. If you copied `options.txt` to your Desktop and your old settings look different, close the game and put that file back in the old profile's folder.

You can delete the new profile later. That also deletes any single-player worlds you made in it.

## Your resource packs

The new profile starts with none. To use yours, copy the files from the `resourcepacks` folder of your old profile into the same folder of the new one, then switch them on in the game under **Options**, **Resource Packs**.

- Default-Dark-Mode, Fancy Crops and enchant-icons work together and look the same as with Iris. Minecraft warns that the first and last were made for an older version. Choose **Yes**. With the dark mode pack some menu titles are hard to read, with Iris too.
- Dramatic Skys shows only with shaders off. With shaders on you get the normal shader sky.
- Clean Connected Glass does nothing, because it needs another mod.
- We have not tested any others.

## Good to know

- The first time you join a world, the game freezes for about 5 to 10 seconds. That is normal. We measured it on the bigger Mac, so a Neo may take longer. Then wait a minute before you use your first portal. The first trip to the Nether and the first trip to the End can also freeze for 5 to 7 seconds, once each.
- The other player's hand can look empty while they hold something. The item appears once they use it or rejoin. Hits still work.
- If joining the server fails with "Network Protocol Error", join again. That is a rare server fault, not your setup.
- For the best speed, plug the Mac in and turn off Low Power Mode (System Settings, then Battery).
- Do not add Iris or Sodium to the new profile. The game will refuse to start. Take that mod out again, even if the message suggests replacing Metality.
- Do not update the mods in the new profile, even if the Modrinth App offers it. These exact versions were tested together.
- Your Render Distance starts at 6. Beyond that, Distant Horizons draws the land. A server without far land support only fills it in as you explore.
- FullBright is installed but switched off, because it changes how the shaders look.
