import { Capacitor, CapacitorHttp } from '@capacitor/core';

let installed = false;

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8' },
  });
}

async function readBody(input, init) {
  let raw = init?.body;
  if (raw === undefined && typeof Request !== 'undefined' && input instanceof Request) {
    try { raw = await input.clone().text(); } catch {}
  }
  if (!raw || typeof raw !== 'string') return {};
  try { return JSON.parse(raw); } catch { return {}; }
}

/**
 * Installs an on-device /api/* router for standalone Android/iOS APK builds.
 * Intercepts local /api/* calls and executes them directly via YouTube Music InnerTube
 * over CapacitorHttp so the APK works anywhere without a laptop or backend server.
 */
export function installNativeApiBridge() {
  if (installed || typeof window === 'undefined' || !Capacitor.isNativePlatform()) {
    return;
  }
  installed = true;

  const origFetch = window.fetch.bind(window);

  window.fetch = async (input, init = {}) => {
    const rawUrl = typeof Request !== 'undefined' && input instanceof Request ? input.url : String(input);
    let parsedUrl;
    try {
      parsedUrl = new URL(rawUrl, window.location.origin);
    } catch {
      return origFetch(input, init);
    }

    const pathname = parsedUrl.pathname || '';
    const isLocalOrigin = parsedUrl.origin === window.location.origin || parsedUrl.hostname === 'localhost';
    if (!isLocalOrigin || !pathname.startsWith('/api/')) {
      return origFetch(input, init);
    }

    const method = (init?.method || (typeof Request !== 'undefined' && input instanceof Request ? input.method : 'GET')).toUpperCase();

    try {
      const ytMod = await import('./innertube.js');

      // 1. Auth Session
      if (pathname === '/api/auth/session') {
        if (method === 'POST') {
          const body = await readBody(input, init);
          if (body.cookie) ytMod.setSessionCookie(body.cookie);
        }
        const profile = await ytMod.getYouTubeUserProfile();
        return jsonResponse({ success: true, user: profile });
      }

      if (pathname === '/api/auth/logout' && method === 'POST') {
        ytMod.clearSessionCookie();
        return jsonResponse({ success: true });
      }

      // 2. 2-Way Like / Subscribe / Playlist Mutations
      if ((pathname === '/api/like' || pathname === '/api/unlike') && method === 'POST') {
        const body = await readBody(input, init);
        const videoId = body.videoId || parsedUrl.searchParams.get('videoId') || '';
        const res = pathname === '/api/like'
          ? await ytMod.likeYouTubeTrack(videoId)
          : await ytMod.unlikeYouTubeTrack(videoId);
        return jsonResponse(res);
      }

      if ((pathname === '/api/subscribe' || pathname === '/api/unsubscribe') && method === 'POST') {
        const body = await readBody(input, init);
        const channelId = body.channelId || parsedUrl.searchParams.get('channelId') || '';
        const res = pathname === '/api/subscribe'
          ? await ytMod.subscribeYouTubeChannel(channelId)
          : await ytMod.unsubscribeYouTubeChannel(channelId);
        return jsonResponse(res);
      }

      if (pathname === '/api/playlist/create' && method === 'POST') {
        const body = await readBody(input, init);
        const res = await ytMod.createYouTubePlaylist(body.title, body.description, body.videoIds);
        return jsonResponse(res);
      }

      if (pathname === '/api/playlist/add' && method === 'POST') {
        const body = await readBody(input, init);
        const res = await ytMod.addToYouTubePlaylist(body.playlistId, body.videoId);
        return jsonResponse(res);
      }

      if (pathname === '/api/playlist/import') {
        const body = method === 'POST' ? await readBody(input, init) : {};
        const urlOrId = body.url || body.playlistId || parsedUrl.searchParams.get('url') || parsedUrl.searchParams.get('list') || parsedUrl.searchParams.get('id') || '';
        const res = await ytMod.importPlaylistByUrl(urlOrId);
        return jsonResponse(res);
      }

      // 3. Library Sync
      if (pathname === '/api/ytmusic/library') {
        const body = method === 'POST' ? await readBody(input, init) : {};
        const lib = await ytMod.getYouTubeMusicLibrary({
          cookie: body.cookie || '',
          visitorData: body.visitorData || '',
          sapisid: body.sapisid || '',
        });
        return jsonResponse(lib);
      }

      // 4. Home Feed
      if (pathname === '/api/home' || pathname === '/api/home/feed') {
        const feed = await ytMod.getHomeFeedData();
        return jsonResponse(feed);
      }

      // 5. Search & Suggestions
      if (pathname === '/api/search/suggestions') {
        const q = parsedUrl.searchParams.get('q') || '';
        const list = await ytMod.getSearchSuggestions(q);
        return jsonResponse(list);
      }

      if (pathname === '/api/search') {
        const q = parsedUrl.searchParams.get('q') || '';
        const type = parsedUrl.searchParams.get('type') || 'all';
        const continuation = parsedUrl.searchParams.get('continuation') || null;
        const results = await ytMod.searchMusic(q, type, continuation);
        return jsonResponse(results);
      }

      // 6. Artist / Album / Playlist / Next
      if (pathname.startsWith('/api/artist/')) {
        const id = decodeURIComponent(pathname.replace('/api/artist/', ''));
        const data = await ytMod.getArtistDetails(id);
        return jsonResponse(data);
      }

      if (pathname.startsWith('/api/album/') || pathname.startsWith('/api/playlist/')) {
        const id = decodeURIComponent(
          pathname.startsWith('/api/album/') ? pathname.replace('/api/album/', '') : pathname.replace('/api/playlist/', '')
        );
        const data = await ytMod.getAlbumDetails(id);
        return jsonResponse(data);
      }

      if (pathname.startsWith('/api/next/')) {
        const id = decodeURIComponent(pathname.replace('/api/next/', ''));
        const data = await ytMod.getWatchNext(id);
        return jsonResponse(data);
      }

      // 7. Audio Stream URL Resolution (Direct CDN on Phone)
      if (pathname.startsWith('/api/stream/')) {
        const id = decodeURIComponent(pathname.replace('/api/stream/', ''));
        const quality = parsedUrl.searchParams.get('quality') || 'max';
        const codec = parsedUrl.searchParams.get('codec') || 'mp4';
        const info = await ytMod.resolveAudioStream(id, quality, codec);
        return jsonResponse(info);
      }

      // 8. Lyrics via lrclib.net
      if (pathname === '/api/lyrics') {
        const title = parsedUrl.searchParams.get('title') || '';
        const artist = parsedUrl.searchParams.get('artist') || '';
        const lrcUrl = `https://lrclib.net/api/get?track_name=${encodeURIComponent(title)}&artist_name=${encodeURIComponent(artist)}`;
        const lrcRes = await CapacitorHttp.request({ url: lrcUrl, method: 'GET', responseType: 'json' });
        if (lrcRes.status === 200 && lrcRes.data) {
          return jsonResponse({
            lrc: lrcRes.data.syncedLyrics || lrcRes.data.plainLyrics || '',
            source: lrcRes.data.syncedLyrics ? 'synced' : lrcRes.data.plainLyrics ? 'plain' : 'none',
          });
        }
        return jsonResponse({ lrc: '', source: 'none' });
      }

      return jsonResponse({ error: `Unhandled native API route: ${pathname}` }, 404);
    } catch (err) {
      console.error(`[NativeApiBridge] ${pathname} error:`, err);
      return jsonResponse({ success: false, error: err?.message || 'Native API error' }, 500);
    }
  };

  console.log('[NativeApiBridge] On-device YouTube Music API bridge installed.');
}
