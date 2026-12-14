// Cardo headset and music controls, shared by the Cardo page, the Cardo pop-out on the map and the map's mini player.
//
// Everything goes through the Sled Helper app on the sled screen, which listens only on the screen itself
// (127.0.0.1:8765). Sled Helper can see the headset connection, change the volume, and control the music.
// Cardo does not let other apps send intercom or group commands to its headsets, so for those Sled Helper
// (2.1 and later) runs the Cardo remote: Cardo Connect underneath Sled Helper's own glove-size screen, which shows
// Cardo's buttons and presses them for you. Buttons pinned there show on the map and work in one tap.
// Older Sled Helpers can only open Cardo Connect at its Quick Access screen.
'use strict';
window.SledCardo = (function () {
  const HELPER = 'http://127.0.0.1:8765';
  const CARDO_PKG = 'com.cardo.smartset';
  const ANDROID_INTENT = {      // used only when Sled Helper is not there to open things for us
    app: 'intent:#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;package=' + CARDO_PKG + ';end',
    bluetooth: 'intent:#Intent;action=android.settings.BLUETOOTH_SETTINGS;end'
  };
  const onAndroid = /Android/i.test(navigator.userAgent);

  async function ask(path) {
    const stop = new AbortController(), timer = setTimeout(() => stop.abort(), 1800);
    try { return await (await fetch(HELPER + path, { signal: stop.signal, cache: 'no-store' })).json(); }
    finally { clearTimeout(timer); }
  }

  // A phone or iPhone has no Sled Helper and does not need one: its own volume buttons and Cardo Connect do the job.
  function isPhone() { return !onAndroid || Math.min(screen.width, screen.height) < 550; }

  // What the headset and the music are doing now.
  // Gives { helper: false } when Sled Helper is not answering (not installed, switched off, or this is a phone).
  async function status() {
    let audio;
    try { audio = await ask('/audio'); } catch (e) { return { helper: false }; }
    if (!audio || !audio.ok) return { helper: false };
    const pct = audio.max ? Math.round(audio.vol / audio.max * 100) : 0;
    return {
      helper: true,
      headset: audio.headset || '',            // the headset's name, or empty when none is connected
      volume: audio.muted ? 0 : pct,           // 0 to 100
      muted: !!audio.muted,
      locked: !!audio.fixed,                   // the screen maker has locked the volume
      song: (await nowPlaying()).song
    };
  }

  // Just the music, for the mini player on the map (lighter than status()).
  // Gives { helper: false } without Sled Helper, otherwise { helper: true, song } where song is null when no music app is open.
  async function nowPlaying() {
    let s;
    try { s = await ask('/now'); } catch (e) { return { helper: false, song: null }; }
    if (!s || !s.ok) return { helper: false, song: null };
    if (!s.active) return { helper: true, song: null };
    return { helper: true, song: { title: s.title || 'Unknown song', artist: s.artist || '', app: s.app || '', playing: !!s.playing,
      art: s.art ? HELPER + '/art?k=' + encodeURIComponent(s.art) : '' } };      // the album picture, or '' when the music app has none
  }

  // A problem worth showing the rider after a volume press, or '' when all went well.
  function volumeProblem(a) {
    if (a.fixed) return "This screen's volume is locked, so apps and headsets cannot change it. Look for a volume setting in the screen maker's own Settings.";
    if (a.stuck) return 'The screen did not take that volume change. The screen maker may control volume itself; try its own volume control.';
    return '';
  }

  // what: 'up', 'down' or 'mute'. Gives { ok, problem }.
  async function volume(what) {
    try {
      const a = await ask('/vol?do=' + what);
      if (a && a.ok) return { ok: true, problem: volumeProblem(a) };
      return { ok: false, problem: (a && a.why) || 'Sled Helper could not change the volume.' };
    } catch (e) { return { ok: false, problem: 'Could not reach Sled Helper.' }; }
  }

  // what: 'toggle' (play or pause), 'next' or 'prev'. Gives { ok, problem }.
  async function music(what) {
    try { await ask('/cmd?do=' + what); return { ok: true, problem: '' }; }
    catch (e) { return { ok: false, problem: 'Could not reach Sled Helper.' }; }
  }

  // The Cardo remote. Gives { ok, pins: [{ name, run }] } where ok means this Sled Helper has the remote and it is switched on,
  // or { ok: false, why } with a sentence for the rider.
  async function remoteInfo() {
    try {
      const r = await ask('/cardopins');
      if (r && r.ok && r.remote) return { ok: true, pins: Array.isArray(r.pins) ? r.pins : [] };
      if (r && r.ok) return { ok: false, why: "Switch on Sled Helper's Cardo helper: open Sled Helper and do its Step 5." };
    } catch (e) { }
    return { ok: false, why: '' };              // no Sled Helper, or one from before the remote
  }

  // Open the Cardo remote; with run (a pinned button's list of labels) it presses them and comes straight back.
  // Gives a sentence to show the rider, or '' when it opened.
  async function remote(run) {
    try {
      const r = await ask('/cardo?remote=1' + (run ? '&run=' + encodeURIComponent(JSON.stringify(run)) : ''));
      if (r && r.ok) return '';
      if (r && r.why) return 'Cardo: ' + r.why;
    } catch (e) { }
    return 'Could not reach Sled Helper.';
  }

  // Older Sled Helper: opens Cardo Connect on its Quick Access screen (Private, Bridge, mute the group and more).
  // Gives a sentence to show the rider, or '' when it went straight there.
  async function intercom() {
    try {
      const r = await ask('/cardo?tap=' + encodeURIComponent('Quick Access'));
      if (r && r.ok && r.assist) return '';
      if (r && r.ok) return 'Cardo Connect is open: tap Quick Access. To make this one tap, open Sled Helper and do its Step 5.';
      if (r && r.why) return 'Cardo Connect: ' + r.why;
    } catch (e) { }
    return open('app');                          // older Sled Helper, or none: open Cardo Connect the plain way
  }

  // which: 'app' (Cardo Connect) or 'bluetooth' (pair or switch headset). Gives a sentence to show, or ''.
  async function open(which) {
    const name = which === 'app' ? 'Cardo Connect' : 'Bluetooth settings';
    try {
      const r = await ask(which === 'app' ? '/open?pkg=' + CARDO_PKG : '/open?what=bluetooth');
      if (r && r.ok) return '';
      if (r && r.why) return name + ': ' + r.why;
    } catch (e) { }
    if (!onAndroid) return which === 'app' ? 'Open the Cardo Connect app on this device.' : "Pair the headset in this device's Bluetooth settings.";
    location.href = ANDROID_INTENT[which];
    return 'If nothing opened, start ' + name + ' from All apps.';
  }

  // Said to the headset, so both hands stay on the bars. Works on any device.
  const VOICE = ['"Hey Cardo, call intercom"', '"Hey Cardo, end call"', '"Hey Cardo, music on" / "music off"', '"Hey Cardo, next track"', '"Hey Cardo, volume up" / "volume down"', '"Hey Cardo, battery status"'];

  return { status, nowPlaying, volume, music, remoteInfo, remote, intercom, open, isPhone, VOICE };
})();
