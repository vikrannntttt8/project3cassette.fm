import { Capacitor, CapacitorHttp } from '@capacitor/core';
import { Innertube, UniversalCache, ClientType, Platform } from 'youtubei.js';
import { cleanTrackTitle } from '../utils/titleCleaner.js';

// Setup custom JavaScript function evaluator for signature/nsig deciphering
Platform.shim.eval = (data, env) => {
  const fn = new Function(...Object.keys(env), data.output);
  return fn(...Object.values(env));
};

const SESSION_FILE = '.yt_session.json';
const BROWSER_COOKIE_KEY = 'yt_music_session_cookie';
const isNode = typeof window === 'undefined';

let nodeFsModule = null;
async function getNodeFs() {
  if (!isNode) return null;
  if (!nodeFsModule) {
    const modName = 'node:fs';
    nodeFsModule = await import(/* @vite-ignore */ modName);
  }
  return nodeFsModule.default || nodeFsModule;
}

function getPersistedCookieSync() {
  if (!isNode) {
    try {
      return localStorage.getItem(BROWSER_COOKIE_KEY) || null;
    } catch {
      return null;
    }
  }
  return null;
}

async function getPersistedCookieAsync() {
  if (!isNode) {
    return getPersistedCookieSync();
  }
  try {
    const fs = await getNodeFs();
    if (fs && fs.existsSync(SESSION_FILE)) {
      const data = JSON.parse(fs.readFileSync(SESSION_FILE, 'utf8'));
      return data.cookie || null;
    }
  } catch (e) {
    console.warn('[Innertube] Could not read persisted session:', e.message);
  }
  return null;
}

async function savePersistedCookie(cookie) {
  if (!isNode) {
    try {
      if (cookie) localStorage.setItem(BROWSER_COOKIE_KEY, cookie);
      else localStorage.removeItem(BROWSER_COOKIE_KEY);
    } catch {}
    return;
  }
  try {
    const fs = await getNodeFs();
    if (!fs) return;
    if (cookie) {
      fs.writeFileSync(SESSION_FILE, JSON.stringify({ cookie, savedAt: new Date().toISOString() }, null, 2));
      console.log('[Innertube] Persisted YouTube session cookie to', SESSION_FILE);
    } else if (fs.existsSync(SESSION_FILE)) {
      fs.unlinkSync(SESSION_FILE);
      console.log('[Innertube] Removed persisted session from', SESSION_FILE);
    }
  } catch (e) {
    console.warn('[Innertube] Could not save persisted session:', e.message);
  }
}

// Native Capacitor HTTP fetch adapter so InnerTube can send Cookie/Origin/User-Agent without CORS or header stripping
async function capacitorNativeFetch(input, init = {}) {
  const isReq = typeof Request !== 'undefined' && input instanceof Request;
  const url = isReq ? input.url : String(input);
  const method = (init.method || (isReq ? input.method : 'GET')).toUpperCase();

  const headersObj = {};
  const addHeaders = (h) => {
    if (!h) return;
    if (typeof Headers !== 'undefined' && h instanceof Headers) {
      h.forEach((v, k) => { headersObj[k] = v; });
    } else if (Array.isArray(h)) {
      h.forEach(([k, v]) => { headersObj[k] = v; });
    } else if (typeof h === 'object') {
      Object.entries(h).forEach(([k, v]) => { if (v !== undefined) headersObj[k] = String(v); });
    }
  };
  if (isReq) addHeaders(input.headers);
  addHeaders(init.headers);

  let data = init.body;
  if (isReq && data === undefined && method !== 'GET' && method !== 'HEAD') {
    try { data = await input.clone().text(); } catch {}
  }
  if (data instanceof Uint8Array || data instanceof ArrayBuffer) {
    data = new TextDecoder().decode(data);
  }

  const res = await CapacitorHttp.request({
    url,
    method,
    headers: headersObj,
    data: data !== undefined ? data : undefined,
    responseType: 'text',
  });

  const bodyStr = typeof res.data === 'string' ? res.data : JSON.stringify(res.data ?? '');
  const respHeaders = new Headers();
  if (res.headers && typeof res.headers === 'object') {
    Object.entries(res.headers).forEach(([k, v]) => {
      if (v !== undefined && v !== null) {
        try { respHeaders.set(k, Array.isArray(v) ? v.join(', ') : String(v)); } catch {}
      }
    });
  }

  return new Response(bodyStr, {
    status: res.status || 200,
    headers: respHeaders,
  });
}

let innertubeInstance = null;
let initPromise = null;
let currentSessionCookie = getPersistedCookieSync();

export function setSessionCookie(cookie) {
  currentSessionCookie = cookie || null;
  savePersistedCookie(cookie);
  innertubeInstance = null;
  initPromise = null;
}

export function clearSessionCookie() {
  currentSessionCookie = null;
  savePersistedCookie(null);
  innertubeInstance = null;
  initPromise = null;
}

/**
 * Get or initialize the singleton Innertube client.
 * UniversalCache enabled, session generated locally.
 * If user has authenticated via YouTube/Google, session cookies are injected.
 */
export async function getInnertube(forceRefresh = false) {
  if (innertubeInstance && !forceRefresh) return innertubeInstance;

  if (forceRefresh) {
    innertubeInstance = null;
    initPromise = null;
  }

  if (!initPromise) {
    initPromise = (async () => {
      const savedCookie = currentSessionCookie || await getPersistedCookieAsync();
      currentSessionCookie = savedCookie;

      const options = {
        cache: new UniversalCache(true), // In-memory cache to prevent stale player decipher errors
        client_type: ClientType.MUSIC, // WEB_REMIX YouTube Music client
        cookie: savedCookie || undefined,
      };

      if (!isNode && Capacitor.isNativePlatform()) {
        options.fetch = capacitorNativeFetch;
      }

      try {
        const yt = await Innertube.create(options);
        innertubeInstance = yt;
        console.log('[Innertube] Initialized YouTube Music client! Logged in:', !!yt.session.logged_in);
        return yt;
      } catch (err) {
        initPromise = null;
        console.error('[Innertube] Init error:', err);
        throw err;
      }
    })();
  }

  return initPromise;
}

/**
 * Fetch authenticated YouTube Music User Profile from official Google Account Menu
 */
export async function getYouTubeUserProfile() {
  const yt = await getInnertube();
  let userProfile = {
    id: 'yt_user',
    name: 'YouTube Music Listener',
    avatar: null,
    handle: '@youtubemusic',
    isYouTubeAccount: true,
    isLoggedIn: !!yt.session.logged_in,
  };

  try {
    const menu = await yt.actions.execute('/account/account_menu').catch(() => null);
    const header = menu?.data?.actions?.[0]?.openPopupAction?.popup?.multiPageMenuRenderer?.header?.activeAccountHeaderRenderer;
    if (header) {
      if (header.accountName?.runs?.[0]?.text) {
        userProfile.name = header.accountName.runs[0].text;
      }
      if (header.channelHandle?.runs?.[0]?.text) {
        userProfile.handle = header.channelHandle.runs[0].text;
      }
      if (header.accountPhoto?.thumbnails?.[0]?.url) {
        userProfile.avatar = header.accountPhoto.thumbnails[0].url;
      }
    }
  } catch (err) {
    console.warn('[Innertube] Account menu profile extraction error:', err);
  }

  return userProfile;
}

/**
 * Like a track directly on YouTube Music (2-way sync)
 */
export async function likeYouTubeTrack(videoId) {
  if (!videoId) throw new Error('Missing videoId');
  const yt = await getInnertube();
  await yt.session.actions.execute('/like/like', {
    target: { videoId },
  });
  return { success: true, videoId };
}

/**
 * Unlike a track directly on YouTube Music (2-way sync)
 */
export async function unlikeYouTubeTrack(videoId) {
  if (!videoId) throw new Error('Missing videoId');
  const yt = await getInnertube();
  await yt.session.actions.execute('/like/removelike', {
    target: { videoId },
  });
  return { success: true, videoId };
}

/**
 * Subscribe to an artist on YouTube Music (2-way sync)
 */
export async function subscribeYouTubeChannel(channelId) {
  if (!channelId) throw new Error('Missing channelId');
  const yt = await getInnertube();
  await yt.session.actions.execute('/subscription/subscribe', {
    channelIds: [channelId],
  });
  return { success: true, channelId };
}

/**
 * Unsubscribe from an artist on YouTube Music (2-way sync)
 */
export async function unsubscribeYouTubeChannel(channelId) {
  if (!channelId) throw new Error('Missing channelId');
  const yt = await getInnertube();
  await yt.session.actions.execute('/subscription/unsubscribe', {
    channelIds: [channelId],
  });
  return { success: true, channelId };
}

/**
 * Create a new playlist on YouTube Music (2-way sync)
 */
export async function createYouTubePlaylist(title, description = '', videoIds = []) {
  if (!title) throw new Error('Missing playlist title');
  const yt = await getInnertube();
  const payload = {
    title,
    privacyStatus: 'PRIVATE',
  };
  if (description) payload.description = description;
  if (Array.isArray(videoIds) && videoIds.length > 0) payload.videoIds = videoIds;
  const res = await yt.session.actions.execute('/playlist/create', payload);
  const playlistId = res?.data?.playlistId || '';
  return { success: true, playlistId, browseId: playlistId ? `VL${playlistId}` : '' };
}

/**
 * Add a track to an existing YouTube Music playlist (2-way sync)
 */
export async function addToYouTubePlaylist(playlistId, videoId) {
  if (!playlistId || !videoId) throw new Error('Missing playlistId or videoId');
  const cleanId = String(playlistId).replace(/^VL/, '').replace(/^ytm_/, '');
  const yt = await getInnertube();
  await yt.session.actions.execute('/browse/edit_playlist', {
    playlistId: cleanId,
    actions: [{ action: 'ACTION_ADD_VIDEO', addedVideoId: videoId }],
  });
  return { success: true, playlistId: cleanId, videoId };
}

/**
 * Universal Thumbnail Resolver
 * Deeply inspects all variants of InnerTube & YouTube thumbnail structures:
 * - Array of thumbnail objects: [ { url, width, height }, ... ]
 * - MusicThumbnail object: { type: 'MusicThumbnail', contents: [ { url, width, height }, ... ] }
 * - Nested renderer: item.thumbnailRenderer.musicThumbnailRenderer.thumbnail.thumbnails
 * - Flat item.thumbnails: [ { url, width, height }, ... ]
 * - item.thumbnail: [ ... ] or item.thumbnail.contents / item.thumbnail.thumbnails
 * - Strapline / Header variants: item.strapline_thumbnail.contents
 * - Direct string URL
 * - Always selects the highest resolution (largest width/height) to avoid blurry 60x60 thumbnails
 * - Optional fallback to videoId/hqdefault if ID is provided
 */
export function resolveThumbnail(itemOrThumbnail, fallbackVideoId = null) {
  if (!itemOrThumbnail) {
    return fallbackVideoId ? `https://i.ytimg.com/vi/${fallbackVideoId}/hqdefault.jpg` : '';
  }

  if (typeof itemOrThumbnail === 'string' && itemOrThumbnail.trim()) {
    return itemOrThumbnail.trim();
  }

  let candidates = [];

  // 1. Direct array of { url, width, height }
  if (Array.isArray(itemOrThumbnail)) {
    candidates = itemOrThumbnail;
  }
  // 2. MusicThumbnail / MusicThumbnailRenderer with .contents
  else if (Array.isArray(itemOrThumbnail?.contents)) {
    candidates = itemOrThumbnail.contents;
  }
  // 3. Object with .thumbnail
  else if (itemOrThumbnail?.thumbnail) {
    if (Array.isArray(itemOrThumbnail.thumbnail)) {
      candidates = itemOrThumbnail.thumbnail;
    } else if (Array.isArray(itemOrThumbnail.thumbnail?.contents)) {
      candidates = itemOrThumbnail.thumbnail.contents;
    } else if (Array.isArray(itemOrThumbnail.thumbnail?.thumbnails)) {
      candidates = itemOrThumbnail.thumbnail.thumbnails;
    } else if (typeof itemOrThumbnail.thumbnail === 'string') {
      return itemOrThumbnail.thumbnail.trim();
    }
  }
  // 4. Object with .thumbnails
  else if (Array.isArray(itemOrThumbnail?.thumbnails)) {
    candidates = itemOrThumbnail.thumbnails;
  }
  // 5. item.thumbnailRenderer.musicThumbnailRenderer or musicThumbnailRenderer
  else if (itemOrThumbnail?.thumbnailRenderer?.musicThumbnailRenderer) {
    const mtr = itemOrThumbnail.thumbnailRenderer.musicThumbnailRenderer;
    candidates = mtr.thumbnail?.thumbnails || mtr.thumbnail?.contents || [];
  }
  else if (itemOrThumbnail?.musicThumbnailRenderer) {
    const mtr = itemOrThumbnail.musicThumbnailRenderer;
    candidates = mtr.thumbnail?.thumbnails || mtr.thumbnail?.contents || [];
  }
  // 6. Strapline / Header variants
  else if (itemOrThumbnail?.strapline_thumbnail?.contents) {
    candidates = itemOrThumbnail.strapline_thumbnail.contents;
  }
  else if (itemOrThumbnail?.header?.thumbnail) {
    return resolveThumbnail(itemOrThumbnail.header.thumbnail, fallbackVideoId);
  }

  if (Array.isArray(candidates) && candidates.length > 0) {
    const valid = candidates.filter((c) => c && typeof (c.url || c.link) === 'string');
    if (valid.length > 0) {
      const hasDims = valid.some((c) => (Number(c.width) || 0) > 0 || (Number(c.height) || 0) > 0);
      if (hasDims) {
        // Sort descending by width, then height
        valid.sort((a, b) => {
          const wA = Number(a.width) || 0;
          const wB = Number(b.width) || 0;
          if (wB !== wA) return wB - wA;
          const hA = Number(a.height) || 0;
          const hB = Number(b.height) || 0;
          return hB - hA;
        });
        const best = valid[0]?.url || valid[0]?.link;
        if (best) return best;
      } else {
        // In InnerTube/YouTube thumbnail arrays without dimensions, last item is the highest resolution
        const last = valid[valid.length - 1];
        const best = last?.url || last?.link || valid[0]?.url || valid[0]?.link;
        if (best) return best;
      }
    }
  }

  if (fallbackVideoId) {
    return `https://i.ytimg.com/vi/${fallbackVideoId}/hqdefault.jpg`;
  }

  return '';
}

/**
 * Helper to parse a song item into a clean unified schema.
 */
function parseSongItem(item) {
  const id = item.id || '';
  const rawTitle = typeof item.title === 'string' ? item.title : (item.title?.text || item.title || 'Unknown Title');
  
  const firstArtist = Array.isArray(item.artists) && item.artists.length > 0 ? item.artists[0] : null;
  const flexRuns = item.flex_columns?.[1]?.title?.runs || [];
  const flexArtistRun = flexRuns.find((r) => r.endpoint?.payload?.browseId?.startsWith('UC')) || flexRuns[0];
  const flexArtistText = item.flex_columns?.[1]?.title?.text?.split('•')?.[0]?.trim() || '';

  const artist = item.artists?.map((a) => a.name).filter(Boolean).join(', ')
    || item.author?.name
    || (typeof item.author === 'string' ? item.author : '')
    || flexArtistRun?.text
    || flexArtistText
    || 'Unknown Artist';
  const artistId = firstArtist?.channel_id || firstArtist?.id || flexArtistRun?.endpoint?.payload?.browseId || undefined;

  const album = item.album?.name || (typeof item.album === 'string' ? item.album : undefined);
  const albumId = item.album?.id || item.album?.browse_id || item.album?.browseId || item.album_id || undefined;

  // Clean raw YouTube clutter into clean Spotify/Apple-grade typography
  const title = cleanTrackTitle(rawTitle, artist);

  let duration = 0;
  if (typeof item.duration?.seconds === 'number') {
    duration = item.duration.seconds;
  } else if (item.duration?.text) {
    const parts = item.duration.text.split(':').map(Number);
    if (parts.length === 2) duration = parts[0] * 60 + parts[1];
    else if (parts.length === 3) duration = parts[0] * 3600 + parts[1] * 60 + parts[2];
  }

  const thumbnail = resolveThumbnail(item, id);

  // Extract musicVideoType & detect pure studio Art Tracks (ATV)
  const musicVideoType = item.overlay?.content?.endpoint?.payload?.watchEndpointMusicSupportedConfigs?.watchEndpointMusicConfig?.musicVideoType
    || item.endpoint?.payload?.watchEndpointMusicSupportedConfigs?.watchEndpointMusicConfig?.musicVideoType
    || item.video_type
    || (item.album?.name ? 'MUSIC_VIDEO_TYPE_ATV' : undefined);

  const isAudioTrack = musicVideoType === 'MUSIC_VIDEO_TYPE_ATV' || Boolean(item.album?.name && item.artists?.length);

  // Check if official release (official artist channel, topic, or verified badge)
  const isOfficial = Boolean(
    isAudioTrack
    || item.badges?.some?.((b) => b.label?.toLowerCase().includes('official') || b.style?.includes('OFFICIAL'))
    || item.is_explicit === false
    || (item.album?.name && item.artists?.length)
  );

  const artistsList = Array.isArray(item.artists) && item.artists.length > 0
    ? item.artists.map((a) => ({
        name: typeof a === 'string' ? a : (a?.name || a?.title || 'Artist'),
        id: a?.channel_id || a?.id || a?.browseId || a?.browse_id || undefined,
      }))
    : [{ name: artist, id: artistId }];

  return {
    id,
    videoId: id,
    youtubeId: id,
    title,
    rawTitle,
    artist,
    artists: artistsList,
    artistId,
    album,
    albumId,
    duration,
    thumbnail,
    cover: thumbnail,
    thumbnailUrl: thumbnail,
    isOfficial,
    isAudioTrack,
    musicVideoType,
    type: 'song',
  };
}

/**
 * 1a. getSearchSuggestions(query: string)
 * Fetches real-time debounced autocomplete search predictions from YouTube Music with rich entity detection.
 */
export async function getSearchSuggestions(query) {
  if (!query || !query.trim()) return [];
  const trimmed = query.trim();
  try {
    const yt = await getInnertube();

    // 1. First attempt rich YouTube Music suggestions
    try {
      const musicSug = await yt.music.getSearchSuggestions(trimmed);
      if (Array.isArray(musicSug) && musicSug.length > 0) {
        const parsed = [];
        for (const section of musicSug) {
          const contents = section.contents || [];
          for (const item of contents) {
            if (item.type === 'SearchSuggestion') {
              const text = item.suggestion?.text || item.endpoint?.payload?.query || '';
              if (text && !parsed.some((p) => p.text?.toLowerCase() === text.toLowerCase())) {
                parsed.push({
                  text,
                  type: 'query',
                });
              }
            } else if (item.id && item.title) {
              const artist = item.artists?.map((a) => a.name).join(', ') || item.author?.name || '';
              const album = item.album?.name || '';
              const thumb = resolveThumbnail(item, item.id);
              parsed.push({
                id: item.id,
                videoId: item.id,
                text: cleanTrackTitle(item.title, artist),
                title: cleanTrackTitle(item.title, artist),
                artist,
                album,
                thumbnail: thumb,
                type: 'song',
              });
            }
          }
        }
        if (parsed.length > 0) return parsed.slice(0, 8);
      }
    } catch (musicErr) {
      console.warn('[Innertube] Music suggestions note:', musicErr.message);
    }

    // 2. Fallback to standard InnerTube suggestions
    const sug = await yt.getSearchSuggestions(trimmed);
    if (Array.isArray(sug) && sug.length > 0) {
      return sug
        .map((s) => {
          const text = typeof s === 'string' ? s : (s?.text || s?.query || '');
          return text ? { text, type: 'query' } : null;
        })
        .filter(Boolean)
        .slice(0, 8);
    }
  } catch (err) {
    console.warn('[Innertube] Suggestions warning:', err.message);
  }
  return [];
}

/**
 * 1. searchMusic(query: string, type: 'all' | 'songs' | 'albums' | 'artists' | ..., continuationToken?: string)
 * Queries YouTube Music with shelf-based nested structures for 'all' and continuation tokens for infinite scroll.
 */
export async function searchMusic(query, type = 'all', continuationToken = null) {
  if (!query && !continuationToken) return { results: [], shelves: null, topResult: null, continuation: null };

  const yt = await getInnertube();
  const q = (query || '').trim();

  // ── Continuation Fetching ───────────────────────────────────────────────
  if (continuationToken) {
    try {
      const rawCont = await yt.actions.execute('/search', {
        continuation: continuationToken,
        client: 'YTMUSIC',
      });
      const parsed = Parser.parseResponse(rawCont.data);
      const rawList = parsed.continuation_contents?.contents || [];

      const items = rawList.map((item) => {
        if (type === 'artists' || type === 'artist') {
          const thumb = resolveThumbnail(item);
          return {
            id: item.id || '',
            browseId: item.id || '',
            name: item.name || item.title || 'Unknown Artist',
            title: item.name || item.title || 'Unknown Artist',
            thumbnail: thumb,
            cover: thumb,
            type: 'artist',
          };
        }
        if (type === 'albums' || type === 'album') {
          const thumb = resolveThumbnail(item);
          return {
            id: item.id || '',
            browseId: item.id || '',
            title: item.title || 'Unknown Album',
            artist: item.artists?.map((x) => x.name).filter(Boolean).join(', ') || item.author?.name || 'Unknown Artist',
            year: item.year || '',
            thumbnail: thumb,
            cover: thumb,
            type: 'album',
          };
        }
        if (type === 'community_playlists' || type === 'featured_playlists' || type === 'playlists' || type === 'playlist') {
          const thumb = resolveThumbnail(item);
          return {
            id: item.id || item.playlist_id || item.browse_id || '',
            browseId: item.id || item.playlist_id || item.browse_id || '',
            playlistId: item.id || item.playlist_id || item.browse_id || '',
            title: item.title?.text || item.title || 'Playlist',
            artist: item.author?.name || item.author || 'YouTube Music',
            itemCount: item.item_count || item.track_count || 'Playlist',
            thumbnail: thumb,
            cover: thumb,
            type: 'playlist',
          };
        }
        return parseSongItem(item);
      }).filter((t) => t.id && t.id.length >= 2);

      return {
        results: items,
        continuation: parsed.continuation_contents?.continuation || null,
      };
    } catch (err) {
      console.warn('[Innertube] Search continuation error:', err);
      return { results: [], continuation: null };
    }
  }

  // Helper for general YouTube video search fallback
  const searchGeneralVideos = async (limit = 20) => {
    try {
      const searchResults = await yt.search(q, { type: 'video' });
      const contents = searchResults.videos || searchResults.contents || [];
      return contents.slice(0, limit).map((v) => {
        const id = v.id || v.video_id || '';
        const title = typeof v.title === 'string' ? v.title : (v.title?.text || 'Unknown Title');
        const artist = typeof v.author === 'string' ? v.author : (v.author?.name || v.owner?.name || 'Unknown Artist');
        const duration = typeof v.duration?.seconds === 'number' ? v.duration.seconds : (Number(v.duration) || 0);
        const thumbnail = resolveThumbnail(v, id);
        return {
          id,
          videoId: id,
          title,
          artist,
          duration,
          thumbnail,
          cover: thumbnail,
          thumbnailUrl: thumbnail,
          isOfficial: false,
          type: 'song',
        };
      }).filter((t) => t.id && t.id.length >= 10);
    } catch (e) {
      console.warn('[Innertube] YouTube general video search fallback failed:', e);
      return [];
    }
  };

  // ── Tab: Songs ──────────────────────────────────────────────────────────
  if (type === 'songs' || type === 'song') {
    try {
      const searchResults = await yt.music.search(q, { type: 'song' });
      const contents = searchResults.songs?.contents || searchResults.contents || [];
      const songs = contents.map(parseSongItem).filter((t) => t.id && t.id.length >= 10);

      const qLower = q.toLowerCase();
      const wantsRemixOrSlowed = qLower.includes('slow') || qLower.includes('reverb') || qLower.includes('remix') || qLower.includes('cover');

      const filtered = wantsRemixOrSlowed
        ? songs
        : songs.filter((s) => {
            const tLower = s.title.toLowerCase();
            return !tLower.includes('slowed') &&
                   !tLower.includes('reverb') &&
                   !tLower.includes('fan made') &&
                   !tLower.includes('remake') &&
                   !tLower.includes('8d audio');
          });

      filtered.sort((a, b) => {
        if (a.isOfficial && !b.isOfficial) return -1;
        if (!a.isOfficial && b.isOfficial) return 1;
        return 0;
      });

      let continuationToken = null;
      if (searchResults.has_continuation) {
        continuationToken = searchResults.contents?.firstOfType?.('MusicShelf')?.continuation || searchResults.contents?.[0]?.continuation || null;
      }

      if (filtered.length > 0) {
        return { results: filtered, continuation: continuationToken };
      }
    } catch (err) {
      console.warn('[Innertube] YouTube Music song search failed, trying general search:', err);
    }

    const fallback = await searchGeneralVideos(20);
    return { results: fallback, continuation: null };
  }

  // ── Tab: Albums ─────────────────────────────────────────────────────────
  if (type === 'albums' || type === 'album') {
    try {
      const searchResults = await yt.music.search(q, { type: 'album' });
      const contents = searchResults.albums?.contents || searchResults.contents || [];

      const albums = contents.map((a) => {
        const id = a.id || '';
        const title = a.title || 'Unknown Album';
        const firstArtist = Array.isArray(a.artists) && a.artists.length > 0 ? a.artists[0] : null;
        const artist = a.artists?.map((x) => x.name).filter(Boolean).join(', ') || a.author?.name || 'Unknown Artist';
        const artistId = firstArtist?.channel_id || firstArtist?.id || undefined;
        const year = a.year || '';
        const thumbnail = resolveThumbnail(a);

        return {
          id,
          browseId: id,
          title,
          artist,
          artistId,
          year,
          thumbnail,
          cover: thumbnail,
          type: 'album',
        };
      }).filter((a) => a.id);

      let continuationToken = null;
      if (searchResults.has_continuation) {
        continuationToken = searchResults.contents?.firstOfType?.('MusicShelf')?.continuation || searchResults.contents?.[0]?.continuation || null;
      }

      return { results: albums, continuation: continuationToken };
    } catch (err) {
      console.warn('[Innertube] Album search error:', err);
      return { results: [], continuation: null };
    }
  }

  // ── Tab: Artists ────────────────────────────────────────────────────────
  if (type === 'artists' || type === 'artist') {
    try {
      const searchResults = await yt.music.search(q, { type: 'artist' });
      const contents = searchResults.artists?.contents || searchResults.contents || [];

      const artists = contents.map((art) => {
        const id = art.id || '';
        const name = art.name || art.title || 'Unknown Artist';
        const thumbnail = resolveThumbnail(art);

        return {
          id,
          browseId: id,
          name,
          title: name,
          thumbnail,
          cover: thumbnail,
          type: 'artist',
        };
      }).filter((art) => art.id);

      let continuationToken = null;
      if (searchResults.has_continuation) {
        continuationToken = searchResults.contents?.firstOfType?.('MusicShelf')?.continuation || searchResults.contents?.[0]?.continuation || null;
      }

      return { results: artists, continuation: continuationToken };
    } catch (err) {
      console.warn('[Innertube] Artist search error:', err);
      return { results: [], continuation: null };
    }
  }

  // ── Tab: Videos ─────────────────────────────────────────────────────────
  if (type === 'videos' || type === 'video') {
    try {
      const searchResults = await yt.music.search(q, { type: 'video' });
      const contents = searchResults.videos?.contents || searchResults.contents || [];
      const videos = contents.map(parseSongItem).filter((t) => t.id && t.id.length >= 10);
      
      let continuationToken = null;
      if (searchResults.has_continuation) {
        continuationToken = searchResults.contents?.firstOfType?.('MusicShelf')?.continuation || searchResults.contents?.[0]?.continuation || null;
      }

      if (videos.length > 0) return { results: videos, continuation: continuationToken };
    } catch (err) {
      console.warn('[Innertube] YouTube Music video search note:', err.message);
    }
    const fallback = await searchGeneralVideos(20);
    return { results: fallback, continuation: null };
  }

  // ── Tab: Podcasts ───────────────────────────────────────────────────────
  if (type === 'podcasts' || type === 'podcast') {
    try {
      const searchResults = await yt.music.search(q, { type: 'podcast' }).catch(() => null)
        || await yt.music.search(q, { type: 'episode' }).catch(() => null);
      const contents = searchResults?.podcasts?.contents || searchResults?.episodes?.contents || searchResults?.contents || [];
      const podcasts = contents.map((item) => {
        const id = item.id || item.video_id || '';
        const thumb = resolveThumbnail(item, id);
        return {
          id,
          videoId: id,
          title: item.title?.text || item.title || 'Unknown Episode',
          artist: item.author?.name || item.author || item.artists?.[0]?.name || 'Podcast Host',
          duration: typeof item.duration?.seconds === 'number' ? item.duration.seconds : 0,
          thumbnail: thumb,
          cover: thumb,
          type: 'podcast',
        };
      }).filter((p) => p.id);

      return { results: podcasts, continuation: null };
    } catch (err) {
      console.warn('[Innertube] Podcast search note:', err.message);
    }
    const fallback = await searchGeneralVideos(15);
    return { results: fallback, continuation: null };
  }

  // ── Tab: Community Playlists / Playlists ─────────────────────────────────
  if (type === 'community_playlists' || type === 'community' || type === 'playlists' || type === 'playlist') {
    try {
      const searchResults = await yt.music.search(q, { type: 'playlist' });
      const contents = searchResults.playlists?.contents || searchResults.contents || [];
      const list = contents.map((pl) => {
        const id = pl.id || pl.playlist_id || pl.browse_id || '';
        const thumb = resolveThumbnail(pl);
        return {
          id,
          browseId: id,
          playlistId: id,
          title: pl.title?.text || pl.title || 'Community Playlist',
          artist: pl.author?.name || pl.author || 'YouTube Music Curator',
          itemCount: pl.item_count || pl.track_count || 'Playlist',
          thumbnail: thumb,
          cover: thumb,
          type: 'playlist',
        };
      }).filter((pl) => pl.id);

      let continuationToken = null;
      if (searchResults.has_continuation) {
        continuationToken = searchResults.contents?.firstOfType?.('MusicShelf')?.continuation || searchResults.contents?.[0]?.continuation || null;
      }

      return { results: list, continuation: continuationToken };
    } catch (err) {
      console.warn('[Innertube] Community playlist search error:', err);
      return { results: [], continuation: null };
    }
  }

  // ── Tab: Featured Playlists ─────────────────────────────────────────────
  if (type === 'featured_playlists' || type === 'featured') {
    try {
      const searchResults = await yt.music.search(q, { type: 'featured_playlist' }).catch(() => null)
        || await yt.music.search(`${q} mix`, { type: 'playlist' }).catch(() => null);
      const contents = searchResults?.featured_playlists?.contents || searchResults?.playlists?.contents || searchResults?.contents || [];
      const list = contents.map((pl) => {
        const id = pl.id || pl.playlist_id || pl.browse_id || '';
        const thumb = resolveThumbnail(pl);
        return {
          id,
          browseId: id,
          playlistId: id,
          title: pl.title?.text || pl.title || 'Featured Mix',
          artist: pl.author?.name || 'Curated by YouTube Music',
          thumbnail: thumb,
          cover: thumb,
          type: 'playlist',
        };
      }).filter((pl) => pl.id);

      return { results: list, continuation: null };
    } catch (err) {
      console.warn('[Innertube] Featured playlist search error:', err);
      return { results: [], continuation: null };
    }
  }

  // ── Tab: All (Shelf-Based Architecture + Top Result Card) ────────────────
  try {
    let topResult = null;

    // 1. Fetch main search to inspect Top Result (MusicCardShelf)
    try {
      const mainSearch = await yt.music.search(q);
      const contents = mainSearch.contents || [];
      const cardShelf = contents.find((c) => c.type === 'MusicCardShelf');
      if (cardShelf) {
        const thumb = resolveThumbnail(cardShelf.thumbnail || cardShelf);
        const title = cardShelf.title?.toString() || 'Top Result';
        const subtitle = cardShelf.subtitle?.toString() || '';
        const subtitleLower = subtitle.toLowerCase();

        let cardType = 'song';
        if (subtitleLower.includes('artist')) cardType = 'artist';
        else if (subtitleLower.includes('album') || subtitleLower.includes('ep') || subtitleLower.includes('single')) cardType = 'album';
        else if (subtitleLower.includes('playlist')) cardType = 'playlist';
        else if (subtitleLower.includes('video')) cardType = 'video';

        const browseId = cardShelf.title?.endpoint?.payload?.browseId
          || cardShelf.on_tap?.payload?.browseId
          || cardShelf.buttons?.[0]?.endpoint?.payload?.browseId
          || undefined;

        const videoId = cardShelf.title?.endpoint?.payload?.videoId
          || cardShelf.on_tap?.payload?.videoId
          || cardShelf.buttons?.[0]?.endpoint?.payload?.videoId
          || undefined;

        const cleanedTitle = cleanTrackTitle(title, subtitle);

        topResult = {
          id: videoId || browseId || 'top-result',
          videoId: videoId || undefined,
          browseId: browseId || undefined,
          title: cleanedTitle,
          rawTitle: title,
          subtitle,
          artist: subtitle,
          name: cleanedTitle,
          thumbnail: thumb,
          cover: thumb,
          type: cardType,
          buttons: cardShelf.buttons?.map((b) => b.text?.toString()).filter(Boolean) || [],
        };
      }
    } catch (cardErr) {
      console.warn('[Innertube] Main card search note:', cardErr.message);
    }

    // 2. Fetch parallel categories for dedicated shelves
    const [songRes, albumRes, artistRes, videoRes, plRes] = await Promise.allSettled([
      yt.music.search(q, { type: 'song' }),
      yt.music.search(q, { type: 'album' }),
      yt.music.search(q, { type: 'artist' }),
      yt.music.search(q, { type: 'video' }),
      yt.music.search(q, { type: 'playlist' }),
    ]);

    let songs = (songRes.status === 'fulfilled' ? (songRes.value.songs?.contents || songRes.value.contents || []) : [])
      .map(parseSongItem)
      .filter((t) => t.id && t.id.length >= 10);

    // Prioritize pure studio Art Tracks (ATV) over video companion cuts
    songs.sort((a, b) => {
      if (a.isAudioTrack && !b.isAudioTrack) return -1;
      if (!a.isAudioTrack && b.isAudioTrack) return 1;
      return 0;
    });

    if (songs.length === 0) {
      songs = await searchGeneralVideos(15);
    }

    const albums = (albumRes.status === 'fulfilled' ? (albumRes.value.albums?.contents || albumRes.value.contents || []) : [])
      .map((a) => {
        const thumb = resolveThumbnail(a);
        return {
          id: a.id || '',
          browseId: a.id || '',
          title: a.title || 'Unknown Album',
          artist: a.artists?.map((x) => x.name).filter(Boolean).join(', ') || a.author?.name || 'Unknown Artist',
          year: a.year || '',
          thumbnail: thumb,
          cover: thumb,
          type: 'album',
        };
      })
      .filter((a) => a.id);

    const artists = (artistRes.status === 'fulfilled' ? (artistRes.value.artists?.contents || artistRes.value.contents || []) : [])
      .map((art) => {
        const thumb = resolveThumbnail(art);
        return {
          id: art.id || '',
          browseId: art.id || '',
          name: art.name || art.title || 'Unknown Artist',
          title: art.name || art.title || 'Unknown Artist',
          thumbnail: thumb,
          cover: thumb,
          type: 'artist',
        };
      })
      .filter((art) => art.id);

    const videos = (videoRes.status === 'fulfilled' ? (videoRes.value.videos?.contents || videoRes.value.contents || []) : [])
      .map(parseSongItem)
      .filter((t) => t.id && t.id.length >= 10);

    const playlists = (plRes.status === 'fulfilled' ? (plRes.value.playlists?.contents || plRes.value.contents || []) : [])
      .map((pl) => {
        const thumb = resolveThumbnail(pl);
        return {
          id: pl.id || pl.playlist_id || pl.browse_id || '',
          browseId: pl.id || pl.playlist_id || pl.browse_id || '',
          playlistId: pl.id || pl.playlist_id || pl.browse_id || '',
          title: pl.title?.text || pl.title || 'Playlist',
          artist: pl.author?.name || pl.author || 'YouTube Music',
          itemCount: pl.item_count || pl.track_count || 'Playlist',
          thumbnail: thumb,
          cover: thumb,
          type: 'playlist',
        };
      })
      .filter((pl) => pl.id);

    // If topResult was not found in MusicCardShelf, pick most prominent match
    if (!topResult) {
      const qLower = q.toLowerCase();
      const directArtist = artists.find((a) => a.name.toLowerCase() === qLower || a.name.toLowerCase().startsWith(qLower));
      if (directArtist) {
        topResult = { ...directArtist, subtitle: 'Artist' };
      } else if (songs.length > 0) {
        const bestSong = songs.find((s) => s.isAudioTrack) || songs[0];
        topResult = { ...bestSong, subtitle: `Song • ${bestSong.artist || 'Artist'}` };
      } else if (albums.length > 0) {
        topResult = { ...albums[0], subtitle: `Album • ${albums[0].artist || 'Artist'}` };
      }
    }

    const allCombined = [
      ...songs.slice(0, 15),
      ...albums.slice(0, 6),
      ...artists.slice(0, 4),
      ...videos.slice(0, 4),
      ...playlists.slice(0, 4),
    ];

    return {
      topResult,
      shelves: {
        songs: songs.slice(0, 10),
        artists: artists.slice(0, 8),
        albums: albums.slice(0, 8),
        videos: videos.slice(0, 6),
        playlists: playlists.slice(0, 8),
      },
      results: allCombined,
      continuation: null,
    };
  } catch (err) {
    console.error('[Innertube] Search all error:', err);
    const fallbackSongs = await searchGeneralVideos(15);
    return {
      topResult: fallbackSongs[0] || null,
      shelves: {
        songs: fallbackSongs,
        artists: [],
        albums: [],
        videos: [],
        playlists: [],
      },
      results: fallbackSongs,
      continuation: null,
    };
  }
}

/**
 * 2. resolveAudioStream(videoId: string, quality: 'max' | 'standard' | 'datasaver' = 'max')
 * Retrieves raw media streams via getBasicInfo.
 * Selects optimal audio-only format enforcing real quality constraints:
 * - max: Highest available Opus (itag 251) or highest-bitrate WebM/AAC
 * - standard: Restricts to ~160kbps ceiling (e.g., itag 140 AAC or mid-tier Opus)
 * - datasaver: Restricts to low-bandwidth ~70-96kbps equivalents (itag 250/249/139)
 * Handles player cipher extraction to return a deciphered, direct streaming URL.
 */
export async function resolveAudioStream(videoId, quality = 'max', codecPreference = 'auto') {
  if (!videoId) throw new Error('videoId is required');

  const yt = await getInnertube();

  // ── Primary: yt.music.getInfo loads the player script needed for cipher decryption ──
  let info = null;
  try {
    info = await yt.music.getInfo(videoId);
  } catch (musicErr) {
    console.error(`[Stream] yt.music.getInfo failed for ${videoId}:`, musicErr.message);
    try {
      info = await yt.getBasicInfo(videoId, 'WEB');
    } catch (basicErr) {
      console.error(`[Stream] yt.getBasicInfo fallback also failed for ${videoId}:`, basicErr.message);
      throw new Error(`Cannot resolve stream info for ${videoId}: ${basicErr.message}`);
    }
  }

  if (!info) {
    throw new Error(`No stream info returned for video: ${videoId}`);
  }

  // Check playability
  const playStatus = info.playability_status?.status;
  if (playStatus === 'ERROR' || playStatus === 'UNPLAYABLE') {
    const reason = info.playability_status?.reason || 'Unplayable';
    console.error(`[Stream] Video ${videoId} is not playable: ${reason}`);
    throw new Error(`Video ${videoId} is not playable: ${reason}`);
  }

  const allAdaptive = info.streaming_data?.adaptive_formats || [];
  const audioFormats = allAdaptive.filter((f) => f.has_audio && !f.has_video);

  let selectedAudio = null;

  if (audioFormats.length > 0) {
    if (codecPreference === 'mp4' || codecPreference === 'aac' || quality === 'high_aac') {
      const aac = audioFormats.find((f) => f.itag === 140 || (f.mime_type && f.mime_type.includes('mp4a.40.2')));
      if (aac) selectedAudio = aac;
    } else if (codecPreference === 'opus' || codecPreference === 'webm') {
      const opus = audioFormats.find((f) => f.itag === 251 || (f.mime_type && f.mime_type.includes('opus')));
      if (opus) selectedAudio = opus;
    }

    if (!selectedAudio) {
      if (quality === 'datasaver' || quality === 'low') {
        // Low-bandwidth ~70-96kbps ceiling (itag 250, 249, 139)
        const low = audioFormats.filter((f) => (f.bitrate || 0) <= 98000);
        if (low.length > 0) {
          low.sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0));
          selectedAudio = low[0];
        } else {
          const sorted = [...audioFormats].sort((a, b) => (a.bitrate || 0) - (b.bitrate || 0));
          selectedAudio = sorted[0];
        }
      } else if (quality === 'standard' || quality === 'medium') {
        // Mid-tier ~160kbps ceiling (prefer AAC itag 140 or mid-tier Opus)
        const mid = audioFormats.filter((f) => (f.bitrate || 0) <= 165000);
        if (mid.length > 0) {
          const aac = mid.find((f) => f.itag === 140);
          if (aac) {
            selectedAudio = aac;
          } else {
            mid.sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0));
            selectedAudio = mid[0];
          }
        } else {
          selectedAudio = audioFormats[0];
        }
      } else {
        // 'max' / 'high' -> Prefer Opus itag 251 or highest bitrate available
        const opus251 = audioFormats.find((f) => f.itag === 251);
        if (opus251) {
          selectedAudio = opus251;
        } else {
          const sorted = [...audioFormats].sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0));
          selectedAudio = sorted[0];
        }
      }
    }
  }

  // Fallback to chooseFormat if adaptive formats empty
  if (!selectedAudio) {
    try {
      selectedAudio = info.chooseFormat({ type: 'audio', quality: quality === 'datasaver' ? 'lowest' : 'best' });
    } catch (chooseErr) {
      console.error(`[Stream] chooseFormat fallback failed for ${videoId}:`, chooseErr.message);
    }
  }

  if (!selectedAudio) {
    console.error(`[Stream] FATAL: No audio format available for ${videoId}. adaptive_formats count:`, (info.streaming_data?.adaptive_formats || []).length);
    throw new Error(`No audio format found for video: ${videoId}`);
  }

  // ── Cipher Decryption Pipeline ──────────────────────────────────────────
  let directStreamUrl = selectedAudio.url;

  if (!directStreamUrl) {
    if (selectedAudio.signature_cipher || selectedAudio.cipher) {
      try {
        if (!yt.session?.player) {
          console.error(`[Stream] yt.session.player is null — cipher decryption will likely fail for ${videoId}`);
        }
        directStreamUrl = await selectedAudio.decipher(yt.session.player);
      } catch (decipherErr) {
        console.error(`[Stream] decipher() failed for ${videoId} (itag ${selectedAudio.itag}):`, decipherErr.message);
        // Re-init Innertube and retry once with a fresh instance
        try {
          innertubeInstance = null;
          initPromise = null;
          const freshYt = await getInnertube();
          const freshInfo = await freshYt.music.getInfo(videoId);
          const freshFormats = (freshInfo.streaming_data?.adaptive_formats || []).filter((f) => f.has_audio && !f.has_video);
          const freshFormat = freshFormats.find((f) => f.itag === selectedAudio.itag) || freshFormats[0];
          if (freshFormat) {
            directStreamUrl = freshFormat.url || await freshFormat.decipher(freshYt.session.player);
          }
        } catch (retryErr) {
          console.error(`[Stream] Retry decipher also failed for ${videoId}:`, retryErr.message);
        }
      }
    } else {
      console.error(`[Stream] Format has no URL and no cipher for ${videoId}, itag: ${selectedAudio.itag}`);
    }
  }

  if (!directStreamUrl) {
    console.error(`[Stream] FATAL: Stream URL resolution completely failed for ${videoId}. itag: ${selectedAudio.itag}, has_cipher: ${!!(selectedAudio.signature_cipher || selectedAudio.cipher)}`);
    throw new Error(`Failed to resolve stream URL for video ${videoId} — check server console for cipher details`);
  }

  const rawBitrate = selectedAudio.bitrate || (quality === 'datasaver' ? 72000 : quality === 'standard' ? 128000 : 160000);
  const kbps = Math.round(rawBitrate / 1000);

  return {
    streamUrl: directStreamUrl,
    bitrate: rawBitrate,
    averageBitrate: selectedAudio.average_bitrate || rawBitrate,
    kbps: `${kbps}kbps`,
    mimeType: selectedAudio.mime_type || 'audio/webm',
    contentLength: selectedAudio.content_length,
    itag: selectedAudio.itag,
    qualityLabel: quality === 'max' ? `Max Opus (${kbps}kbps)` : quality === 'datasaver' ? `Data Saver (${kbps}kbps)` : `Standard (${kbps}kbps)`,
    quality,
  };
}

/**
 * 3. getArtistDetails(browseId: string)
 * Fetches the artist's discography, top songs, and albums using yt.music.getArtist(browseId).
 * Maps and returns full structural shelves matching YouTube Music client parity:
 * - Top Songs (complete list, not limited to 5)
 * - Albums
 * - Singles & EPs
 * - Videos & Live Performances
 * - Playlists
 * - Fans might also like (Similar Artists)
 */
export async function getArtistDetails(rawBrowseId) {
  if (!rawBrowseId) {
    return {
      id: '',
      browseId: '',
      name: 'Unknown Artist',
      description: '',
      thumbnail: '',
      topSongs: [],
      albums: [],
      singles: [],
      videos: [],
      playlists: [],
      similarArtists: [],
      error: 'browseId is required',
    };
  }

  const decodedId = decodeURIComponent(String(rawBrowseId)).trim();
  let artist = null;
  let resolvedId = decodedId;

  try {
    const yt = await getInnertube();

    // 1. If it looks like a valid YouTube browseId (UC... or FEmusic_artist_...), try direct fetch
    if (decodedId.startsWith('UC') || decodedId.startsWith('FEmusic_artist_') || decodedId.startsWith('MPREb_')) {
      try {
        artist = await yt.music.getArtist(decodedId);
        resolvedId = decodedId;
      } catch (err) {
        console.warn(`[Innertube] Direct getArtist failed for ${decodedId}:`, err?.message || err);
      }
    }

    // 2. If artist wasn't resolved yet (e.g. decodedId is a name like "K.K." or direct getArtist failed), search YT Music
    if (!artist) {
      try {
        const searchRes = await yt.music.search(decodedId, { type: 'artist' });
        const candidates = searchRes.artists?.contents || searchRes.contents || [];
        const bestMatch = candidates.find((c) => (c?.id || c?.browseId)?.startsWith('UC')) || candidates[0];
        const foundId = bestMatch?.id || bestMatch?.browseId;
        if (foundId && foundId.startsWith('UC')) {
          artist = await yt.music.getArtist(foundId);
          resolvedId = foundId;
        }
      } catch (err) {
        console.warn(`[Innertube] Search-based artist resolution failed for "${decodedId}":`, err?.message || err);
      }
    }

    // 3. If yt.music.getArtist succeeded, parse rich sections safely
    if (artist) {
      try {
        const name =
          artist.header?.title?.text ||
          artist.header?.title ||
          artist.title?.text ||
          artist.title ||
          artist.name ||
          decodedId;

        const description =
          artist.header?.description?.text ||
          artist.header?.description ||
          artist.description?.text ||
          artist.description ||
          '';

        const thumbnail = resolveThumbnail(
          artist.header?.thumbnail ||
          artist.header?.thumbnails ||
          artist.header?.foreground_thumbnail ||
          artist.header?.background_thumbnail ||
          artist.header ||
          artist.thumbnail ||
          artist.thumbnails
        );

        const parseDuration = (durObj) => {
          if (typeof durObj?.seconds === 'number') return durObj.seconds;
          if (durObj?.text) {
            const parts = String(durObj.text).split(':').map(Number);
            if (parts.length === 2 && !parts.some(isNaN)) return parts[0] * 60 + parts[1];
            if (parts.length === 3 && !parts.some(isNaN)) return parts[0] * 3600 + parts[1] * 60 + parts[2];
          }
          return 0;
        };

        const topSongs = [];
        const albums = [];
        const singles = [];
        const videos = [];
        const playlists = [];
        const similarArtists = [];

        const sections = Array.isArray(artist.sections) ? artist.sections : [];

        for (const sec of sections) {
          if (!sec) continue;
          const rawTitle = (sec.title?.text || sec.header?.title?.text || sec.title || '').toLowerCase();
          const contents = Array.isArray(sec.contents) ? sec.contents : Array.isArray(sec.items) ? sec.items : [];

          // Top Songs
          if (rawTitle.includes('song') || rawTitle.includes('popular') || rawTitle.includes('top track')) {
            for (const s of contents) {
              if (!s) continue;
              const id = s.id || s.videoId || '';
              if (!id) continue;
              const dur = parseDuration(s.duration);
              const thumb = resolveThumbnail(s, id);
              topSongs.push({
                id,
                videoId: id,
                title: s.title?.text || s.title || 'Unknown Title',
                artist: Array.isArray(s.artists)
                  ? s.artists.map((a) => a?.name || a).filter(Boolean).join(', ')
                  : name,
                artistId: resolvedId,
                album: s.album?.name || (typeof s.album === 'string' ? s.album : undefined),
                duration: dur,
                thumbnail: thumb,
                cover: thumb,
                isOfficial: true,
                type: 'song',
              });
            }
          }
          // Singles & EPs
          else if (rawTitle.includes('single') || rawTitle.includes('ep')) {
            for (const a of contents) {
              if (!a) continue;
              const id = a.id || a.browseId || '';
              if (!id) continue;
              const thumb = resolveThumbnail(a);
              singles.push({
                id,
                browseId: id,
                title: a.title?.text || a.title || 'Unknown Single',
                artist: name,
                artistId: resolvedId,
                year: a.year || (a.subtitle?.text ? a.subtitle.text.match(/\b(19\d\d|20\d\d)\b/)?.[1] : ''),
                thumbnail: thumb,
                cover: thumb,
                type: 'album',
                isSingle: true,
              });
            }
          }
          // Albums
          else if (rawTitle.includes('album')) {
            for (const a of contents) {
              if (!a) continue;
              const id = a.id || a.browseId || '';
              if (!id) continue;
              const thumb = resolveThumbnail(a);
              albums.push({
                id,
                browseId: id,
                title: a.title?.text || a.title || 'Unknown Album',
                artist: name,
                artistId: resolvedId,
                year: a.year || (a.subtitle?.text ? a.subtitle.text.match(/\b(19\d\d|20\d\d)\b/)?.[1] : ''),
                thumbnail: thumb,
                cover: thumb,
                type: 'album',
              });
            }
          }
          // Videos & Live Performances
          else if (rawTitle.includes('video') || rawTitle.includes('live') || rawTitle.includes('performance')) {
            for (const v of contents) {
              if (!v) continue;
              const id = v.id || v.videoId || '';
              if (!id) continue;
              const dur = parseDuration(v.duration);
              const thumb = resolveThumbnail(v, id);
              videos.push({
                id,
                videoId: id,
                title: v.title?.text || v.title || 'Music Video',
                artist: name,
                artistId: resolvedId,
                duration: dur,
                views: v.views?.text || v.short_view_count?.text || '',
                thumbnail: thumb,
                cover: thumb,
                type: 'video',
              });
            }
          }
          // Playlists
          else if (rawTitle.includes('playlist') || rawTitle.includes('featured')) {
            for (const p of contents) {
              if (!p) continue;
              const id = p.id || p.browseId || '';
              if (!id) continue;
              const thumb = resolveThumbnail(p);
              playlists.push({
                id,
                browseId: id,
                title: p.title?.text || p.title || 'Playlist',
                artist: name,
                songCount: p.item_count?.text || p.song_count || '',
                thumbnail: thumb,
                cover: thumb,
                type: 'playlist',
              });
            }
          }
          // Similar Artists
          else if (rawTitle.includes('fan') || rawTitle.includes('similar') || rawTitle.includes('like')) {
            for (const art of contents) {
              if (!art) continue;
              const id = art.id || art.browseId || '';
              if (!id) continue;
              const thumb = resolveThumbnail(art);
              similarArtists.push({
                id,
                browseId: id,
                name: art.title?.text || art.name || 'Similar Artist',
                subscribers: art.subscribers?.text || art.subtitle?.text || 'Artist',
                thumbnail: thumb,
                cover: thumb,
                type: 'artist',
              });
            }
          }
        }

        if (topSongs.length === 0 && sections[0]?.contents?.length) {
          for (const s of sections[0].contents) {
            if (!s) continue;
            const id = s.id || s.videoId || '';
            if (!id) continue;
            const dur = parseDuration(s.duration);
            const thumb = resolveThumbnail(s, id);
            topSongs.push({
              id,
              videoId: id,
              title: s.title?.text || s.title || 'Unknown Title',
              artist: name,
              artistId: resolvedId,
              album: s.album?.name || (typeof s.album === 'string' ? s.album : undefined),
              duration: dur,
              thumbnail: thumb,
              cover: thumb,
              isOfficial: true,
              type: 'song',
            });
          }
        }

        return {
          id: resolvedId,
          browseId: resolvedId,
          name,
          description,
          thumbnail,
          topSongs,
          albums,
          singles,
          videos,
          playlists,
          similarArtists,
        };
      } catch (parseErr) {
        console.warn(`[Innertube] Failed to parse rich artist structure for "${decodedId}":`, parseErr);
      }
    }
  } catch (outerErr) {
    console.warn(`[Innertube] Error in getArtistDetails for "${decodedId}":`, outerErr);
  }

  // 4. Fallback search mode if channel couldn't be loaded or parsed directly
  try {
    const [songResults, albumResults] = await Promise.all([
      searchMusic(decodedId, 'songs').catch(() => []),
      searchMusic(decodedId, 'albums').catch(() => []),
    ]);

    const safeSongs = Array.isArray(songResults) ? songResults : [];
    const safeAlbums = Array.isArray(albumResults) ? albumResults : [];
    const fallbackThumb = safeSongs[0]?.thumbnail || safeAlbums[0]?.thumbnail || '';

    return {
      id: resolvedId,
      browseId: resolvedId,
      name: decodedId,
      description: `Discography and tracks for ${decodedId}`,
      thumbnail: fallbackThumb,
      topSongs: safeSongs.slice(0, 20),
      albums: safeAlbums.slice(0, 10),
      singles: [],
      videos: [],
      playlists: [],
      similarArtists: [],
    };
  } catch (searchErr) {
    console.error(`[Innertube] Total failure resolving artist "${decodedId}":`, searchErr);
    return {
      id: resolvedId,
      browseId: resolvedId,
      name: decodedId,
      description: `Artist details for ${decodedId}`,
      thumbnail: '',
      topSongs: [],
      albums: [],
      singles: [],
      videos: [],
      playlists: [],
      similarArtists: [],
      error: searchErr?.message || 'Unable to load artist',
    };
  }
}

/**
 * 4. getPlaylistDetails(playlistId: string)
 * Fetches the full playlist release and tracklist using yt.music.getPlaylist(playlistId).
 */
export async function getPlaylistDetails(playlistId) {
  if (!playlistId) throw new Error('playlistId is required');

  const yt = await getInnertube();
  const pl = await yt.music.getPlaylist(playlistId).catch(() => null)
          || await yt.getPlaylist(playlistId).catch(() => null);

  if (!pl) throw new Error(`Playlist ${playlistId} not found`);

  const title = pl.header?.title?.text || pl.title?.text || (typeof pl.title === 'string' ? pl.title : '') || 'Playlist';
  const artist = pl.header?.author?.name || pl.author?.name || 'YouTube Music';
  const description = pl.header?.description?.text || '';
  const thumbnail = resolveThumbnail(pl.header) || resolveThumbnail(pl);
  const rawItems = pl.items || pl.contents || [];

  const tracks = rawItems.map((item, idx) => {
    const parsed = parseSongItem(item);
    return {
      ...parsed,
      trackNumber: idx + 1,
    };
  }).filter((t) => t.id);

  return {
    id: playlistId,
    browseId: playlistId,
    title,
    artist,
    year: '',
    thumbnail,
    cover: thumbnail,
    description,
    tracks,
    songs: tracks,
  };
}

/**
 * 4b. getAlbumDetails(browseId: string)
 * Fetches the full album release and tracklist using yt.music.getAlbum(browseId).
 */
export async function getAlbumDetails(browseId) {
  if (!browseId) throw new Error('browseId is required');

  if (browseId.startsWith('VL') || browseId.startsWith('PL') || browseId.startsWith('RD')) {
    return await getPlaylistDetails(browseId);
  }

  const yt = await getInnertube();
  const album = await yt.music.getAlbum(browseId);

  const title = album.header?.title?.text || album.title || 'Unknown Album';
  const artist = album.header?.strapline_text_one?.text || album.header?.author?.name || 'Unknown Artist';
  const artistId = album.header?.strapline_text_one?.endpoint?.payload?.browseId || undefined;

  let year = '';
  const subtitleText = album.header?.subtitle?.text || '';
  const yearMatch = subtitleText.match(/\b(19\d\d|20\d\d)\b/);
  if (yearMatch) year = yearMatch[1];

  const thumbnail = resolveThumbnail(
    album.header?.thumbnail
    || album.header?.strapline_thumbnail
    || album.header
    || album.thumbnails
    || album
  );

  const description = album.header?.description?.text || '';

  const tracks = await Promise.all((album.contents || []).map(async (s, index) => {
    let dur = 0;
    if (typeof s.duration?.seconds === 'number') {
      dur = s.duration.seconds;
    } else if (s.duration?.text) {
      const parts = s.duration.text.split(':').map(Number);
      if (parts.length === 2) dur = parts[0] * 60 + parts[1];
      else if (parts.length === 3) dur = parts[0] * 3600 + parts[1] * 60 + parts[2];
    }

    const mvType = s.overlay?.content?.endpoint?.payload?.watchEndpointMusicSupportedConfigs?.watchEndpointMusicConfig?.musicVideoType
      || s.endpoint?.payload?.watchEndpointMusicSupportedConfigs?.watchEndpointMusicConfig?.musicVideoType
      || s.video_type;

    const trackTitle = s.title || `Track ${index + 1}`;
    const trackArtist = s.artists?.map((a) => a.name).filter(Boolean).join(', ') || artist;
    let resolvedId = s.id || '';
    const musicVideoId = mvType === 'MUSIC_VIDEO_TYPE_OMV' ? s.id : undefined;

    // If an EP/Album row links to an Official Music Video (OMV), prefer the studio Art Track (ATV)
    if (mvType === 'MUSIC_VIDEO_TYPE_OMV' && trackTitle) {
      try {
        const atvRes = await yt.music.search(`${trackTitle} ${trackArtist}`, { type: 'song' }).catch(() => null);
        const candidates = (atvRes?.songs?.contents || atvRes?.contents || []).map(parseSongItem);
        const atvMatch = candidates.find(
          (c) => c.isAudioTrack && c.id && c.title?.toLowerCase() === trackTitle.toLowerCase()
        ) || candidates.find((c) => c.isAudioTrack && c.id);
        if (atvMatch?.id) {
          resolvedId = atvMatch.id;
        }
      } catch {}
    }

    // Lock album/EP tracks to the square album cover so video frames don't override album art
    const trackThumb = thumbnail || resolveThumbnail(s, resolvedId);

    return {
      id: resolvedId,
      videoId: resolvedId,
      musicVideoId,
      trackNumber: index + 1,
      title: trackTitle,
      artist: trackArtist,
      artistId: artistId,
      album: title,
      albumId: browseId,
      duration: dur,
      thumbnail: trackThumb,
      cover: trackThumb,
      isAudioTrack: true,
      isOfficial: true,
      type: 'song',
    };
  })).then((list) => list.filter((t) => t.id));

  return {
    id: browseId,
    browseId,
    title,
    artist,
    artistId,
    year,
    thumbnail,
    cover: thumbnail,
    description,
    trackCount: tracks.length,
    tracks,
  };
}

/**
 * 7. getWatchNext(videoId: string)
 * Fetches YouTube Music's "Up Next" / watch playlist recommendations for a videoId.
 * Maps results into normalized song schema and filters out invalid tracks.
 */
export async function getWatchNext(videoId) {
  if (!videoId || typeof videoId !== 'string') return [];
  const yt = await getInnertube();
  try {
    const upNext = await yt.music.getUpNext(videoId);
    const contents = upNext?.contents || [];
    const songs = contents.map((item) => {
      const id = item.video_id || item.id || '';
      const title = item.title?.text || item.title || 'Unknown Title';
      const firstArtist = Array.isArray(item.artists) && item.artists.length > 0 ? item.artists[0] : null;
      const artist = item.artists?.map((a) => a.name).filter(Boolean).join(', ') || item.author || 'Unknown Artist';
      const artistId = firstArtist?.channel_id || firstArtist?.id || undefined;
      const album = item.album?.name || (typeof item.album === 'string' ? item.album : undefined);
      const albumId = item.album?.id || item.album?.browse_id || undefined;

      let duration = 0;
      if (typeof item.duration?.seconds === 'number') {
        duration = item.duration.seconds;
      } else if (item.duration?.text) {
        const parts = item.duration.text.split(':').map(Number);
        if (parts.length === 2) duration = parts[0] * 60 + parts[1];
        else if (parts.length === 3) duration = parts[0] * 3600 + parts[1] * 60 + parts[2];
      }

      const thumbnail = resolveThumbnail(item, id);

      return {
        id,
        videoId: id,
        title,
        artist,
        artistId,
        album,
        albumId,
        duration,
        thumbnail,
        cover: thumbnail,
        thumbnailUrl: thumbnail,
        type: 'song',
      };
    }).filter((s) => s.id && s.id.length >= 10);

    if (songs.length > 0) {
      return songs;
    }
  } catch (err) {
    console.error('[Innertube] getWatchNext error:', err);
  }

  // Graceful Radio Fallback: search for top tracks by current video info / artist
  try {
    const info = await yt.getBasicInfo(videoId);
    const author = info.basic_info?.author || '';
    const title = info.basic_info?.title || '';
    const q = (author || title).replace(/\(.*\)|\[.*\]/g, '').trim();
    if (q) {
      const searchRes = await searchMusic(`${q} song`, 'songs');
      return searchRes.filter((s) => s.id !== videoId).slice(0, 15);
    }
  } catch (fallbackErr) {
    console.warn('[Innertube] Radio fallback search error:', fallbackErr);
  }

  return [];
}

/**
 * 8. getHomeFeedData()
 * Dynamically fetches and categorizes live YouTube Music home feed:
 * - Quick Picks (1-click tracks)
 * - Daily Mixes & Radio
 * - Trending Albums & Releases
 * - Dynamic YouTube Music sections
 */
export async function getHomeFeedData() {
  const yt = await getInnertube();
  try {
    const isLoggedIn = !!yt.session.logged_in;
    const [feedRes, lmRes] = await Promise.allSettled([
      yt.music.getHomeFeed(),
      isLoggedIn ? yt.music.getPlaylist('LM').catch(() => null) : Promise.resolve(null),
    ]);

    // Parse sections from YouTube Music live home feed + up to 5 continuations
    let currentFeed = feedRes.status === 'fulfilled' ? feedRes.value : null;
    const allFeedSections = Array.isArray(currentFeed?.sections) ? [...currentFeed.sections] : [];

    for (let i = 0; i < 5 && currentFeed?.has_continuation; i++) {
      try {
        currentFeed = await currentFeed.getContinuation();
        if (currentFeed?.sections && Array.isArray(currentFeed.sections)) {
          allFeedSections.push(...currentFeed.sections);
        }
      } catch (contErr) {
        console.warn('[Innertube] Home feed continuation warning:', contErr.message);
        break;
      }
    }

    // Dynamic YouTube Music sections
    const dynamicSections = [];
    let extractedQuickPicks = [];
    let extractedTrendingSongs = [];
    let extractedListenAgain = [];
    let extractedAlbums = [];

    for (const sec of allFeedSections) {
      const title = sec.header?.title?.text || sec.title?.text || (typeof sec.title === 'string' ? sec.title : '') || '';
      if (!title || !sec.contents?.length) continue;

      const lowerTitle = title.toLowerCase();

      if ((lowerTitle.includes('quick picks') || lowerTitle.includes('start radio')) && !extractedQuickPicks.length) {
        extractedQuickPicks = sec.contents
          .map(parseSongItem)
          .filter((s) => s.id && s.id.length >= 10 && s.title !== 'Unknown Title');
      }

      if ((lowerTitle.includes('trending songs for you') || lowerTitle.includes('your daily discover')) && !extractedTrendingSongs.length) {
        extractedTrendingSongs = sec.contents
          .map(parseSongItem)
          .filter((s) => s.id && s.id.length >= 10 && s.title !== 'Unknown Title');
      }

      if ((lowerTitle.includes('listen again') || lowerTitle.includes('keep listening')) && !extractedListenAgain.length) {
        extractedListenAgain = sec.contents
          .map(parseSongItem)
          .filter((s) => s.id && s.id.length >= 10 && s.title !== 'Unknown Title');
      }

      if (lowerTitle.includes('albums') && !extractedAlbums.length) {
        extractedAlbums = sec.contents.map((a) => {
          const thumb = resolveThumbnail(a, a.id);
          return {
            id: a.id || a.browseId || '',
            browseId: a.id || a.browseId || '',
            title: a.title?.text || a.title || 'Album',
            artist: a.artists?.map((x) => x.name).filter(Boolean).join(', ') || a.author?.name || 'Artist',
            year: a.year || '',
            thumbnail: thumb,
            cover: thumb,
            type: 'album',
          };
        }).filter((a) => a.id);
      }

      const items = sec.contents.map((item) => {
        const id = item.id || item.video_id || item.endpoint?.payload?.browseId || '';
        const itemTitle = item.title?.text || (typeof item.title === 'string' ? item.title : '') || 'Untitled';
        const subtitle = item.subtitle?.text || (typeof item.subtitle === 'string' ? item.subtitle : '') || '';
        const thumb = resolveThumbnail(item, id);
        const browseId = item.endpoint?.payload?.browseId || (id.startsWith('VL') || id.startsWith('PL') || id.startsWith('MPRE') || id.startsWith('UC') ? id : '');
        const isSong = !browseId && (item.item_type === 'song' || item.endpoint?.name === 'watchEndpoint');
        const type = item.item_type || (browseId?.startsWith('MPRE') ? 'album' : browseId?.startsWith('UC') ? 'artist' : browseId ? 'playlist' : 'song');

        return {
          id,
          browseId: browseId || id,
          videoId: isSong ? id : '',
          title: itemTitle,
          artist: item.artists?.map((x) => x.name).filter(Boolean).join(', ') || subtitle.split('•')[0]?.trim() || '',
          subtitle,
          thumbnail: thumb,
          cover: thumb,
          type,
        };
      }).filter((it) => it.id);

      if (items.length > 0 && !dynamicSections.some((s) => s.title === title)) {
        dynamicSections.push({
          id: title.toLowerCase().replace(/[^\w]/g, '-'),
          title,
          items,
        });
      }
    }

    const lmTracks = (lmRes.status === 'fulfilled' && lmRes.value?.items?.length)
      ? lmRes.value.items.map(parseSongItem).filter((s) => s.id && s.id.length >= 10)
      : [];

    // Listen Again: Prefer YouTube Music's "Listen again" / "Keep listening" shelf, fallback to recent Liked tracks if signed in
    const listenAgain = extractedListenAgain.length > 0
      ? extractedListenAgain.slice(0, 12)
      : lmTracks.slice(0, 8);

    // Quick Picks: Prefer personalized Quick Picks or "Trending songs for you", else generate real radio recommendations from a liked seed (never raw LM list in sequence)
    let quickPicks = extractedQuickPicks.length > 0
      ? extractedQuickPicks
      : extractedTrendingSongs;

    if (!quickPicks.length && lmTracks.length > 0) {
      const seedTrack = lmTracks[Math.floor(Math.random() * Math.min(lmTracks.length, 12))];
      if (seedTrack?.id) {
        const radioTracks = await getWatchNext(seedTrack.id).catch(() => []);
        if (radioTracks.length > 0) {
          quickPicks = radioTracks.slice(0, 20);
        }
      }
    }
    if (!quickPicks.length) {
      const searchFallback = await yt.music.search('top hits songs', { type: 'song' }).catch(() => null);
      quickPicks = (searchFallback?.songs?.contents || searchFallback?.contents || [])
        .map(parseSongItem)
        .filter((s) => s.id && s.id.length >= 10)
        .slice(0, 20);
    }

    // Trending Albums: Prefer feed albums, fallback to search
    let trendingAlbums = extractedAlbums;
    if (!trendingAlbums.length) {
      const albumFallback = await yt.music.search('top trending albums', { type: 'album' }).catch(() => null);
      trendingAlbums = (albumFallback?.albums?.contents || albumFallback?.contents || [])
        .map((a) => {
          const thumb = resolveThumbnail(a);
          return {
            id: a.id || '',
            browseId: a.id || '',
            title: a.title || 'Album',
            artist: a.artists?.map((x) => x.name).filter(Boolean).join(', ') || a.author?.name || 'Artist',
            year: a.year || '',
            thumbnail: thumb,
            cover: thumb,
            type: 'album',
          };
        })
        .filter((a) => a.id)
        .slice(0, 10);
    }

    const mixesSection = dynamicSections.find((s) => s.title.toLowerCase().includes('mix')) || dynamicSections[0];

    return {
      listenAgain,
      quickPicks,
      trendingAlbums,
      dailyMixes: mixesSection?.items?.length ? mixesSection.items : quickPicks.slice(0, 6),
      dynamicSections,
    };
  } catch (err) {
    console.error('[Innertube] getHomeFeedData error:', err);
    return {
      listenAgain: [],
      quickPicks: [],
      trendingAlbums: [],
      dailyMixes: [],
      dynamicSections: [],
    };
  }
}

/**
 * 7. getYouTubeMusicLibrary({ cookie, visitorData, sapisid })
 * Authenticates with YouTube Music via cookies/visitor data and retrieves:
 * - Liked tracks (via 'LM' playlist ID or FEmusic_liked)
 * - User Playlists (via getLibraryPlaylists or FEmusic_library_playlists)
 */
export async function getYouTubeMusicLibrary({ cookie = '', visitorData = '', sapisid = '' } = {}) {
  let yt;
  if (cookie || sapisid) {
    const cleanCookie = cookie ? cookie.trim() : `SAPISID=${sapisid.trim()}; __Secure-3PAPISID=${sapisid.trim()};`;
    setSessionCookie(cleanCookie);
    yt = await getInnertube(true);
  } else {
    yt = await getInnertube();
  }

  const likedSongs = [];
  const playlists = [];

  // ── 1. Fetch Liked Tracks from 'LM' ──────────────────────────────────────
  try {
    const lmPlaylist = await yt.music.getPlaylist('LM').catch(() => null)
                    || await yt.getPlaylist('LM').catch(() => null);

    if (lmPlaylist?.items?.length) {
      for (const item of lmPlaylist.items) {
        const parsed = parseSongItem(item);
        if (parsed.id && !likedSongs.some((s) => s.id === parsed.id)) {
          likedSongs.push({
            ...parsed,
            likedAt: new Date().toISOString(),
          });
        }
      }
    }
  } catch (err) {
    console.warn('[Innertube] Liked tracks fetch warning:', err.message);
  }

  // ── 2. Fetch User Library Playlists & Albums via FEmusic_library_landing ─
  try {
    const browseRes = await yt.actions.execute('/browse', { browseId: 'FEmusic_library_landing' }).catch(() => null);
    const tabs = browseRes?.data?.contents?.singleColumnBrowseResultsRenderer?.tabs;
    const sectionList = tabs?.[0]?.tabRenderer?.content?.sectionListRenderer?.contents;
    const gridItems = sectionList?.[0]?.gridRenderer?.items || [];

    for (const item of gridItems) {
      const r = item.musicTwoRowItemRenderer;
      if (!r) continue;

      const title = r.title?.runs?.[0]?.text || 'Untitled Playlist';
      const subtitle = r.subtitle?.runs?.map((x) => x.text).join('') || '';
      const browseId = r.navigationEndpoint?.browseEndpoint?.browseId || '';

      // Skip Liked Music auto-playlist here since it's returned in likedSongs
      if (!browseId || browseId === 'VLLM' || browseId === 'LM') continue;

      const thumbnails = r.thumbnailRenderer?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
      const thumbnail = thumbnails[thumbnails.length - 1]?.url || '';

      const isPlaylist = browseId.startsWith('VL') || browseId.startsWith('PL');
      const isAlbum = browseId.startsWith('MPRE');
      const playlistId = browseId.replace(/^VL/, '');

      playlists.push({
        id: browseId,
        browseId,
        playlistId,
        title,
        subtitle,
        author: subtitle.split('•')[1]?.trim() || subtitle,
        thumbnail,
        cover: thumbnail,
        type: isPlaylist ? 'playlist' : isAlbum ? 'album' : 'library_item',
        songs: [],
        source: 'youtube_music',
        updatedAt: new Date().toISOString(),
      });
    }
  } catch (err) {
    console.warn('[Innertube] Library landing browse warning:', err.message);
  }

  const profile = await getYouTubeUserProfile().catch(() => null);

  return {
    success: true,
    accountName: profile?.name || 'YouTube Music Account',
    liked: likedSongs,
    playlists,
    stats: {
      likedCount: likedSongs.length,
      playlistsCount: playlists.length,
    },
  };
}

/**
 * 9. extractPlaylistId(urlOrId: string)
 * Parses playlist ID from YouTube / YouTube Music URLs or bare IDs.
 */
export function extractPlaylistId(urlOrId) {
  if (!urlOrId || typeof urlOrId !== 'string') return '';
  const trimmed = urlOrId.trim();

  // If already a clean ID
  if (/^[a-zA-Z0-9_-]{10,}$/.test(trimmed) && !trimmed.includes('/')) {
    return trimmed;
  }

  try {
    const url = new URL(trimmed.startsWith('http') ? trimmed : `https://${trimmed}`);
    const listParam = url.searchParams.get('list');
    if (listParam) return listParam;

    const match = url.pathname.match(/\/playlist\/([a-zA-Z0-9_-]+)/);
    if (match && match[1]) return match[1];
  } catch {
    const match = trimmed.match(/[?&]list=([a-zA-Z0-9_-]+)/i);
    if (match && match[1]) return match[1];
  }

  return trimmed;
}

/**
 * 10. importPlaylistByUrl(urlOrId: string)
 * Fetches public or unlisted YouTube / YouTube Music playlist tracks and metadata.
 */
export async function importPlaylistByUrl(urlOrId) {
  const playlistId = extractPlaylistId(urlOrId);
  if (!playlistId) {
    throw new Error('Invalid YouTube playlist URL or ID provided.');
  }

  const yt = await getInnertube();
  let title = 'Imported Playlist';
  let description = 'Imported from YouTube';
  let thumbnail = '';
  const songs = [];

  try {
    const plData = await yt.music.getPlaylist(playlistId).catch(() => null)
                || await yt.getPlaylist(playlistId).catch(() => null);

    if (plData) {
      title = plData.header?.title?.text 
           || plData.title?.text 
           || (typeof plData.title === 'string' ? plData.title : 'Imported Playlist');
      
      description = plData.header?.description?.text 
                 || plData.description?.text 
                 || (typeof plData.description === 'string' ? plData.description : 'Imported from YouTube');
      
      thumbnail = resolveThumbnail(plData.header?.thumbnail || plData.thumbnails || plData.thumbnail || plData);

      const items = plData.items || plData.videos || plData.contents || [];
      for (const item of items) {
        const parsed = parseSongItem(item);
        if (parsed.id && !songs.some((s) => s.id === parsed.id)) {
          songs.push(parsed);
        }
      }
    }
  } catch (err) {
    console.warn('[Innertube] Direct playlist fetch error:', err.message);
  }

  // Fallback: Browse VL + playlistId
  if (songs.length === 0) {
    try {
      const browseId = playlistId.startsWith('VL') ? playlistId : `VL${playlistId}`;
      const browseData = await yt.actions.execute('/browse', { browseId }).catch(() => null);
      if (browseData?.data) {
        const header = browseData.data.header?.musicResponsiveHeaderRenderer || browseData.data.header?.musicHeaderRenderer;
        if (header) {
          if (header.title?.runs?.[0]?.text) title = header.title.runs[0].text;
          thumbnail = resolveThumbnail(header.thumbnail);
        }

        const traverseSongs = (node) => {
          if (!node || typeof node !== 'object') return;
          if (node.type === 'MusicResponsiveListItem' || node.videoId) {
            const parsed = parseSongItem(node);
            if (parsed.id && !songs.some((s) => s.id === parsed.id)) {
              songs.push(parsed);
            }
          }
          for (const key of Object.keys(node)) {
            if (Array.isArray(node[key])) {
              node[key].forEach(traverseSongs);
            } else if (typeof node[key] === 'object') {
              traverseSongs(node[key]);
            }
          }
        };
        traverseSongs(browseData.data.contents);
      }
    } catch (e) {
      console.warn('[Innertube] Browse playlist fallback error:', e.message);
    }
  }

  if (songs.length === 0) {
    throw new Error('Unable to find any public songs in this playlist. Please ensure the playlist is Public or Unlisted.');
  }

  if (!thumbnail && songs[0]?.thumbnail) {
    thumbnail = songs[0].thumbnail;
  }

  return {
    success: true,
    playlist: {
      id: `imported_${playlistId}_${Date.now()}`,
      playlistId,
      title: title || 'Imported Playlist',
      description: `${songs.length} tracks · Imported from YouTube`,
      thumbnail,
      cover: thumbnail,
      songs,
      source: 'youtube_url_import',
      createdAt: new Date().toISOString(),
    },
    count: songs.length,
  };
}

/**
 * Test user's YouTube Music Auth credentials
 */
export async function testYouTubeMusicAuth({ cookie = '', visitorData = '', sapisid = '' } = {}) {
  try {
    if (!cookie && !visitorData && !sapisid) {
      return { success: false, message: 'No authentication credentials provided.' };
    }
    const yt = await Innertube.create({
      cookie: cookie || undefined,
      visitor_data: visitorData || undefined,
      client_type: ClientType.MUSIC,
    });
    const isAuth = yt.session?.logged_in || Boolean(cookie && (cookie.includes('SAPISID') || cookie.includes('HSID') || cookie.includes('SSID')));
    return {
      success: isAuth,
      message: isAuth ? 'Authentication successful' : 'Unable to verify session with provided credentials',
    };
  } catch (err) {
    return {
      success: false,
      message: err.message || 'Authentication verification failed',
    };
  }
}



