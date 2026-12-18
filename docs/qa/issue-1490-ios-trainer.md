# Issue #1490 — iPhone trainer connection with Powerbeats Pro 2

Physical verification is pending. Compare [TestFlight 1.1.4 (2026121142)](https://github.com/9thLevelSoftware/Project-Phoenix-MP/actions/runs/48715508871/job/149789824136)
at `058e1bd4` with the patched build on the same iPhone and trainer. Record the
build number, iOS version, trainer model, firmware versions and audio settings.
The [reporter's export](https://github.com/9thLevelSoftware/Project-Phoenix-MP/issues/1490#issuecomment-7532781062)
predates the connection-stage diagnostics. Marketing version alone cannot
identify which diagnostics a build includes.

## Compare each build

Enable **Settings → Connection Logs**. Export each run before closing Phoenix
or clearing the log. Note the time of each audio route change.

1. Connect to the trainer with the earbuds in their case. Repeat with AirPods.
2. Connect the Powerbeats to the iPhone first. Then connect Phoenix to the
   trainer. Record whether discovery, connection and live readings each succeed.
3. Start with live trainer readings and then put on the Powerbeats. Keep Phoenix
   open for at least 30 seconds. Check that readings continue to change. Repeat
   with a background and foreground transition.
4. Repeat steps 2 and 3 with the Powerbeats heart-rate sensor enabled and
   disabled if the setting is available. Keep Phoenix's sensor settings fixed.
5. On a stable connection, verify rep counting, normal STOP and the next set.
   Check that polling resumes and that reconnecting never restarts a set.

## Lazy cue players

The reporter's trainer connected and stayed connected with the Powerbeats
connected once the iPhone's audio output was set to the iPhone speaker. nRF
Connect also connected, with Phoenix closed and music playing on the
Powerbeats. So the failure needs Phoenix's audio on the earbuds. Phoenix used
to create and prepare all ~124 cue players at launch and on every foreground,
and a prepared player holds its audio hardware until it plays or stops. Cue
players are now created when a cue first plays, prepared just before playing,
and at most 8 are kept. Whether this fixes the stall is unverified until it
has been tried on the affected hardware.

In addition to the steps above, on the patched build:

1. With the Powerbeats as the audio output, connect Phoenix to the trainer and
   keep live readings for at least a minute.
2. Run a set with rep sounds, rep counts and the rest countdown. Check that
   each cue plays on the Powerbeats without a noticeable delay, then on the
   iPhone speaker.
3. Background and foreground Phoenix during rest. Check that the next cue still
   plays.

In the export, `cue_sounds_resolved` replaces `players_loaded`,
`player_cache_cleared` replaces `players_rebuilt`, and the recovery outcome
`REACTIVATED` replaces `REPREPARED`. `player_result` adds `cachedPlayers`.

## Evaluate failures

- Compare `CONNECT_ATTEMPT` stages and `BLUETOOTH_STATE` with the route times.
  A stall before device setup cannot be caused by that attempt's heartbeat.
- For a polling loss, inspect the first failed monitor read. `WAITING_ADMISSION`
  means the read was waiting for Phoenix's queue. Record the overlapping holder.
  `WRITE` alone cannot identify the command. `AWAITING_RETURN` means the call
  entered the queue and no normal return was observed. Preserve unknown phases.
- If initial connection still stalls, compare service discovery in nRF Connect
  with Phoenix closed, first with the Powerbeats connected, then in their case.
- Redact device identifiers before sharing exports. Keep [#1490](https://github.com/9thLevelSoftware/Project-Phoenix-MP/issues/1490)
  open until both connection orders work on affected hardware with continuous
  telemetry, working rep counts and normal STOP.
