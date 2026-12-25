(function (globalScope) {
'use strict';

const bundledTemplates = {"madara":{"version":"0.1","nsfw":false,"imageHeaders":{"Referer":"{baseUrl}/"},"card":{"title":".post-title a","url":".post-title a@href","cover":"img@data-src|img@src"},"operations":{"popular":{"url":"/manga/page/{page}/?m_orderby=views","items":".page-item-detail"},"latest":{"url":"/manga/page/{page}/?m_orderby=latest","items":".page-item-detail"},"search":{"url":"/page/{page}/?s={query}&post_type=wp-manga","items":".c-tabs-item__content"},"series":{"url":"{url}","idUrl":"/manga/{id}/","fields":{"title":".post-title h1","cover":".summary_image img@data-src|.summary_image img@src","description":".summary__content","author":".author-content","status":".post-status .post-content_item:contains(Status) .summary-content|.post-status .post-content_item:contains(Statut) .summary-content","genres":[".genres-content a"]},"chapters":{"items":".listing-chapters_wrap li.wp-manga-chapter","fields":{"name":"a","url":"a@href","date":".chapter-release-date"}}},"pages":{"url":"{url}","items":".reading-content img","value":"@data-src|@src"}}},"mangastream":{"version":"0.1","nsfw":false,"imageHeaders":{"Referer":"{baseUrl}/"},"card":{"title":"a@title","url":"a@href","cover":"img@data-src|img@src"},"operations":{"popular":{"url":"/manga?page={page}&order=popular","items":".listupd .bsx"},"latest":{"url":"/manga?page={page}&order=update","items":".listupd .bsx"},"search":{"url":"/?s={query}&paged={page}","items":".listupd .bsx"},"series":{"url":"{url}","idUrl":"/manga/{id}","fields":{"title":"h1.entry-title|.thumb img@alt","cover":".thumb img@data-src|.thumb img@src","description":".entry-content-single","author":".imptdt:contains(Auteur) i","status":".imptdt:contains(Statut) i","genres":[".mgen a"]},"chapters":{"items":"#chapterlist li","fields":{"name":".chapternum","url":"a@href","date":".chapterdate"}}},"pages":{"url":"{url}","embeddedJson":"ts_reader.run(","items":"sources.0.images","value":"."}}}};

// --- url.mjs ---
// Pure-JS RFC 3986 / HTTPS-only URL resolver and private-host guard.
// Zero Node or Web API dependencies so iOS JSC and Android QuickJS share identical URL rules.

function inputError(message) {
  throw Object.assign(new Error(message), { kind: 'input' })
}

function removeDotSegments(path) {
  let input = path
  const output = []
  while (input.length) {
    if (input.startsWith('../')) input = input.slice(3)
    else if (input.startsWith('./')) input = input.slice(2)
    else if (input.startsWith('/./')) input = '/' + input.slice(3)
    else if (input === '/.') input = '/'
    else if (input.startsWith('/../')) {
      input = '/' + input.slice(4)
      output.pop()
    } else if (input === '/..') {
      input = '/'
      output.pop()
    } else if (input === '.' || input === '..') {
      input = ''
    } else {
      const next = input.indexOf('/', input.startsWith('/') ? 1 : 0)
      if (next < 0) {
        output.push(input)
        input = ''
      } else {
        output.push(input.slice(0, next))
        input = input.slice(next)
      }
    }
  }
  return output.join('')
}

function encodeUnsafe(text, isQuery) {
  let out = ''
  for (let i = 0; i < text.length; i++) {
    const ch = text[i]
    const code = text.charCodeAt(i)
    if (code <= 0x20 || code >= 0x7f || ch === '<' || ch === '>' || ch === '"' || ch === '`' ||
        (!isQuery && (ch === '{' || ch === '}' || ch === '|'))) {
      out += encodeURIComponent(ch)
    } else {
      out += ch
    }
  }
  return out
}

function parseAbsolute(raw) {
  const match = raw.match(/^([A-Za-z][A-Za-z0-9+.-]*):\/\/([^/?#]*)([^?#]*)(\?[^#]*)?(#.*)?$/)
  if (!match) return null
  const scheme = match[1].toLowerCase()
  if (scheme !== 'https') return { badScheme: true }
  const authority = match[2]
  if (!authority || authority.includes('@')) return { badAuth: true }
  let host, port = ''
  if (authority.startsWith('[')) {
    const end = authority.indexOf(']')
    if (end < 0) return null
    host = authority.slice(0, end + 1).toLowerCase()
    const rest = authority.slice(end + 1)
    if (rest && !/^:\d+$/.test(rest)) return null
    port = rest.slice(1)
  } else {
    const colon = authority.lastIndexOf(':')
    if (colon >= 0) {
      host = authority.slice(0, colon).toLowerCase()
      port = authority.slice(colon + 1)
      if (!/^\d+$/.test(port)) return null
    } else {
      host = authority.toLowerCase()
    }
  }
  if (!host) return null
  if (port === '443') port = ''
  const path = removeDotSegments(match[3] || '/')
  return {
    scheme,
    host,
    port,
    path: path.startsWith('/') ? path : '/' + path,
    search: match[4] ?? '',
    hash: match[5] ?? '',
  }
}

function format(parsed) {
  const authority = parsed.host + (parsed.port ? ':' + parsed.port : '')
  const path = encodeUnsafe(parsed.path || '/', false)
  const search = parsed.search ? '?' + encodeUnsafe(parsed.search.slice(1), true) : ''
  const hash = parsed.hash ? '#' + encodeUnsafe(parsed.hash.slice(1), true) : ''
  return parsed.scheme + '://' + authority + path + search + hash
}

function resolveUrl(value, base) {
  if (typeof value !== 'string') inputError('Expected a credential-free HTTPS URL')
  const trimmed = value.trim()
  if (!trimmed || /[\x00-\x1f\x7f]/.test(trimmed)) inputError('Expected a credential-free HTTPS URL')
  if (/^[A-Za-z][A-Za-z0-9+.-]*:/.test(trimmed) && !/^https:\/\//i.test(trimmed)) {
    inputError('Expected a credential-free HTTPS URL')
  }
  if (/^https:\/\//i.test(trimmed)) {
    const parsed = parseAbsolute(trimmed)
    if (!parsed || parsed.badScheme || parsed.badAuth) inputError('Expected a credential-free HTTPS URL')
    return format(parsed)
  }
  if (trimmed.startsWith('//')) {
    const parsed = parseAbsolute('https:' + trimmed)
    if (!parsed || parsed.badScheme || parsed.badAuth) inputError('Expected a credential-free HTTPS URL')
    return format(parsed)
  }
  if (typeof base !== 'string' || !/^https:\/\//i.test(base.trim())) {
    inputError('Expected a credential-free HTTPS URL')
  }
  const b = parseAbsolute(base.trim())
  if (!b || b.badScheme || b.badAuth) inputError('Expected a credential-free HTTPS URL')

  if (trimmed.startsWith('?')) {
    return format({ ...b, search: trimmed.split('#')[0], hash: trimmed.includes('#') ? '#' + trimmed.split('#').slice(1).join('#') : '' })
  }
  if (trimmed.startsWith('#')) {
    return format({ ...b, hash: trimmed })
  }
  const hashIdx = trimmed.indexOf('#')
  const noHash = hashIdx >= 0 ? trimmed.slice(0, hashIdx) : trimmed
  const hash = hashIdx >= 0 ? trimmed.slice(hashIdx) : ''
  const queryIdx = noHash.indexOf('?')
  const relPath = queryIdx >= 0 ? noHash.slice(0, queryIdx) : noHash
  const search = queryIdx >= 0 ? noHash.slice(queryIdx) : ''
  let merged
  if (relPath.startsWith('/')) {
    merged = removeDotSegments(relPath)
  } else {
    const dir = b.path.slice(0, b.path.lastIndexOf('/') + 1)
    merged = removeDotSegments(dir + relPath)
  }
  return format({ ...b, path: merged.startsWith('/') ? merged : '/' + merged, search, hash })
}

function urlOrigin(url) {
  const match = String(url ?? '').match(/^https:\/\/[^/?#]+/)
  return match ? match[0] : null
}

function ipv4Bytes(host) {
  const parts = host.split('.')
  if (parts.length !== 4 || !parts.every(p => /^\d{1,3}$/.test(p) && Number(p) <= 255)) return null
  return parts.map(Number)
}

function isPrivateHost(hostname) {
  const host = String(hostname ?? '').toLowerCase().replace(/^\[|\]$|\.$/g, '')
  if (!host) return true
  if (host === 'localhost' || host.endsWith('.localhost') || host.endsWith('.local')) return true
  const v4 = ipv4Bytes(host)
  if (v4) {
    const [a, b] = v4
    return a === 0 || a === 10 || a === 127 ||
      (a === 100 && b >= 64 && b <= 127) ||
      (a === 169 && b === 254) ||
      (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && b === 168) ||
      (a === 192 && b === 0) ||
      (a === 198 && (b === 18 || b === 19)) ||
      a >= 224
  }
  if (host.includes(':')) {
    if (host === '::' || host === '::1') return true
    if (/^::ffff:/i.test(host)) return true
    if (/^(?:fc|fd|fe[89ab])/i.test(host)) return true
    if (/^2002:|^2001:0*:/i.test(host)) return true
    const first = parseInt(host.split(':')[0] || '0', 16)
    if (!Number.isFinite(first) || first < 0x2000 || first > 0x3fff) return true
  }
  return false
}


// --- normalize.mjs ---
function fail(kind, message, status, extra) {
  const err = new Error(message)
  err.kind = kind
  if (status !== undefined) err.status = status
  if (extra && typeof extra === 'object') {
    for (const key of ['url', 'method', 'contentType', 'retryAfter', 'retryCode']) {
      if (extra[key] !== undefined) err[key] = extra[key]
    }
  }
  throw err
}

function clean(value) {
  if (value == null) return ''
  if (typeof value !== 'string' && typeof value !== 'number') fail('parse', 'Expected text')
  return String(value).replace(/\s+/g, ' ').trim()
}

function required(value, key) {
  const result = clean(value)
  if (!result) fail('parse', 'Missing ' + key)
  return result
}

function card(row, link, image) {
  return {
    title: required(row.title, 'title'),
    url: link(required(row.url, 'series URL')),
    cover: image(required(row.cover, 'cover')),
  }
}

function status(value) {
  const key = clean(value).toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '')
  if (!key) return 'unknown'
  if (/\b(?:non|not|un)\s*-?\s*(?:fini|complete|completed|finished|termine)\b/.test(key)) return 'ongoing'
  if (/\b(?:hiatus|pause|suspend\w*)\b/.test(key)) return 'hiatus'
  if (/\b(?:cancel\w*|abandon\w*|annul\w*|dropped)\b/.test(key)) return 'cancelled'
  if (/\b(?:complete|completed|finished|termine|acheve|fini)\b/.test(key)) return 'completed'
  if (/\b(?:ongoing|on.going|en cours|nouvel episode|publishing)\b/.test(key) ||
      /\btous\s+les\s+(?:lundis?|mardis?|mercredis?|jeudis?|vendredis?|samedis?|dimanches?)\b/.test(key)) {
    return 'ongoing'
  }
  return 'unknown'
}

function details(row, url, image, chapters) {
  return {
    ...card({ ...row, url }, value => value, image),
    description: clean(row.description),
    status: status(row.status),
    genres: [...new Set([row.genres ?? []].flat().map(clean).filter(Boolean))],
    author: clean(row.author) || null,
    chapters,
  }
}

const monthMap = new Map([
  ['jan', 1], ['janv', 1], ['january', 1], ['janvier', 1],
  ['feb', 2], ['fev', 2], ['fevr', 2], ['february', 2], ['fevrier', 2],
  ['mar', 3], ['mars', 3], ['march', 3],
  ['apr', 4], ['avr', 4], ['april', 4], ['avril', 4],
  ['may', 5], ['mai', 5],
  ['jun', 6], ['juin', 6], ['june', 6],
  ['jul', 7], ['juil', 7], ['juill', 7], ['july', 7], ['juillet', 7],
  ['aug', 8], ['aou', 8], ['aout', 8], ['august', 8],
  ['sep', 9], ['sept', 9], ['september', 9], ['septembre', 9],
  ['oct', 10], ['october', 10], ['octobre', 10],
  ['nov', 11], ['november', 11], ['novembre', 11],
  ['dec', 12], ['december', 12], ['decembre', 12],
])

function calendarDate(year, month, day) {
  const y = +year, m = +month, dNum = +day
  if (!Number.isInteger(y) || !Number.isInteger(m) || !Number.isInteger(dNum) || m < 1 || m > 12 || dNum < 1 || dNum > 31) {
    return null
  }
  const d = new Date(Date.UTC(y, m - 1, dNum))
  if (d.getUTCFullYear() !== y || d.getUTCMonth() !== m - 1 || d.getUTCDate() !== dNum) return null
  return d.toISOString().slice(0, 10)
}

// Keep the site's calendar day. Relative timestamps don't specify a time zone.
function chapterDate(value) {
  if (typeof value === 'number' && Number.isFinite(value) && value > 0) {
    const ms = value > 1e12 ? value : value * 1000
    const d = new Date(ms)
    return Number.isFinite(d.getTime()) ? d.toISOString().slice(0, 10) : null
  }
  const text = clean(value).toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '')
  if (!text) return null
  if (/^\d{10}$/.test(text)) return chapterDate(Number(text))
  if (/^\d{13}$/.test(text)) return chapterDate(Number(text))
  let match = text.match(/^(\d{4})[-/](\d{1,2})[-/](\d{1,2})(?:t|\s|$)/)
  if (match) return calendarDate(match[1], match[2], match[3])
  match = text.match(/^(\d{1,2})[./-](\d{1,2})[./-](\d{4})$/)
  if (match) return calendarDate(match[3], match[2], match[1])
  match = text.match(/^(?:(\d{1,2})(?:er|e|th|st|nd|rd)?\s+)?([a-z]+)\.?(?:\s+(\d{1,2})(?:er|e|th|st|nd|rd)?)?,?\s+(\d{4})$/)
  if (!match) return null
  const month = monthMap.get(match[2])
  if (!month) return null
  return calendarDate(match[4], month, match[1] || match[3])
}

function parseChapterNumber(raw) {
  if (!raw || !/^\d+(?:[.,]\d+)?$/.test(raw)) return null
  const num = Number(raw.replace(',', '.'))
  return Number.isFinite(num) ? num : null
}

const chapterKeywordRe = /(?:^|[^\p{L}\p{N}])(?:ch(?:apter|apitre|ap)?\.?|(?:ep|ép)(?:isode)?\.?|#)\s*(\d+(?:[.,]\d+)?)/iu

function chapter(row, link, language) {
  const name = clean(row.name)
  const explicit = parseChapterNumber(clean(row.number))
  const fromName = explicit !== null ? explicit
    : parseChapterNumber(name.match(chapterKeywordRe)?.[1] ?? name.match(/^\s*(\d+(?:[.,]\d+)?)(?:\s|$)/)?.[1])
  const number = fromName
  const prefix = language === 'fr' ? 'Chapitre' : 'Chapter'
  const entry = {
    name: name || (number == null ? prefix : prefix + ' ' + number),
    url: link(required(row.url, 'chapter URL')),
    number,
    date: chapterDate(row.date),
  }
  const scanlator = clean(row.scanlator)
  if (scanlator) entry.scanlator = scanlator
  return entry
}

function unique(rows) {
  const seen = new Set()
  return rows.filter(row => {
    if (seen.has(row.url)) return false
    seen.add(row.url)
    return true
  })
}


// --- html.mjs ---
// Linear-time inert HTML tree scanner and CSS selector subset. No DOM or regex backtracking.
const entities = {
  amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ', hellip: '…', rsquo: '’',
  lsquo: '‘', ldquo: '“', rdquo: '”', ndash: '–', mdash: '—', laquo: '«', raquo: '»',
  bull: '•', copy: '©', middot: '·', times: '×', sol: '/', colon: ':', thinsp: ' ',
  oelig: 'œ', OElig: 'Œ', szlig: 'ß', euro: '€', trade: '™', reg: '®', shy: '\u00ad',
  zwj: '\u200d', zwnj: '\u200c', deg: '°', prime: '′', Prime: '″', plusmn: '±',
  frac12: '½', frac14: '¼', frac34: '¾', hearts: '♥', star: '☆',
}
for (const [i, key] of 'agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml'.split(' ').entries()) {
  entities[key] = String.fromCharCode(224 + i)
  entities[key[0].toUpperCase() + key.slice(1)] = entities[key].toUpperCase()
}

// HTML5 Windows-1252 C1 numeric character reference table (128–159).
const win1252 = {
  128: '€', 130: '‚', 131: 'ƒ', 132: '„', 133: '…', 134: '†', 135: '‡', 136: 'ˆ',
  137: '‰', 138: 'Š', 139: '‹', 140: 'Œ', 142: 'Ž', 145: '‘', 146: '’', 147: '“',
  148: '”', 149: '•', 150: '–', 151: '—', 152: '˜', 153: '™', 154: 'š', 155: '›',
  156: 'œ', 158: 'ž', 159: 'Ÿ',
}

function decode(s) {
  return s.replace(/&(#x[a-f0-9]+|#\d+|[a-z][a-z0-9]*);/gi, (whole, key) => {
    if (key[0] !== '#') {
      if (Object.hasOwn(entities, key)) return entities[key]
      const lower = key.toLowerCase()
      return Object.hasOwn(entities, lower) ? entities[lower] : whole
    }
    const n = key[1].toLowerCase() === 'x' ? parseInt(key.slice(2), 16) : Number(key.slice(1))
    if (Object.hasOwn(win1252, n)) return win1252[n]
    return n && n <= 0x10ffff && !(n >= 0xd800 && n <= 0xdfff) ? String.fromCodePoint(n) : ''
  })
}

const emptyTags = new Set('area base br col embed hr img input link meta param source track wbr'.split(' '))
const rawTags = new Set(['script', 'style', 'textarea', 'title', 'noscript'])
const blockTags = /^(?:address|article|aside|blockquote|details|div|dl|fieldset|figcaption|figure|footer|form|h[1-6]|header|hgroup|hr|main|menu|nav|ol|p|pre|section|table|ul)$/
const textSpaceTags = /^(?:br|p|div|li|hr|td|th|tr|h[1-6])$/

function node(tag, parent) {
  return { tag, parent, attrs: Object.create(null), children: [], index: 0, content: [] }
}

const isWs = code => code === 32 || code === 9 || code === 10 || code === 13 || code === 12
const isAsciiAlpha = code => (code >= 65 && code <= 90) || (code >= 97 && code <= 122)
const isTagChar = code => isAsciiAlpha(code) || (code >= 48 && code <= 57) || code === 45 || code === 58 || code === 95

function autoClose(current, nextTag) {
  if (current.tag === 'p' && blockTags.test(nextTag)) return current.parent
  if (current.tag === 'li' && nextTag === 'li') return current.parent
  if (current.tag === 'option' && nextTag === 'option') return current.parent
  if ((current.tag === 'dt' || current.tag === 'dd') && (nextTag === 'dt' || nextTag === 'dd')) return current.parent
  if ((current.tag === 'td' || current.tag === 'th') && (nextTag === 'td' || nextTag === 'th' || nextTag === 'tr')) return current.parent
  if (current.tag === 'tr' && nextTag === 'tr') return current.parent
  return current
}

function findRawClose(html, start, name) {
  const len = html.length
  const needle = '</' + name
  let pos = start
  while (pos < len) {
    const idx = html.indexOf('<', pos)
    if (idx < 0) return null
    if (html.slice(idx, idx + needle.length).toLowerCase() === needle) {
      let end = idx + needle.length
      while (end < len && isWs(html.charCodeAt(end))) end++
      if (end < len && html.charCodeAt(end) === 62) {
        return { start: idx, after: end + 1 }
      }
    }
    pos = idx + 1
  }
  return null
}

// O(N) single-pass scanner; never backtracks on unclosed '<' or malformed quotes.
function parseHtml(html) {
  const root = node('#root', null)
  let current = root
  const len = html.length
  let i = 0, textStart = 0, count = 0

  const flushText = end => {
    if (end > textStart) current.content.push(decode(html.slice(textStart, end)))
  }

  while (i < len) {
    const lt = html.indexOf('<', i)
    if (lt < 0) {
      flushText(len)
      break
    }
    if (lt + 1 >= len) {
      flushText(len)
      break
    }
    const nextCode = html.charCodeAt(lt + 1)

    // Comment or declaration (including short comments <!--> and <!--->)
    if (nextCode === 33) {
      flushText(lt)
      if (html.startsWith('<!--', lt)) {
        if (html.charCodeAt(lt + 4) === 62) i = lt + 5
        else if (html.startsWith('<!-->', lt) || html.startsWith('<!--->', lt)) {
          i = html.indexOf('>', lt + 4) + 1
        } else {
          const end = html.indexOf('-->', lt + 4)
          i = end >= 0 ? end + 3 : len
        }
      } else {
        const end = html.indexOf('>', lt + 2)
        i = end >= 0 ? end + 1 : len
      }
      textStart = i
      continue
    }

    // Closing tag </name>
    if (nextCode === 47) {
      if (!isAsciiAlpha(html.charCodeAt(lt + 2))) {
        i = lt + 1
        continue
      }
      let p = lt + 2
      while (p < len && isTagChar(html.charCodeAt(p))) p++
      const name = html.slice(lt + 2, p).toLowerCase()
      while (p < len && isWs(html.charCodeAt(p))) p++
      if (p < len && html.charCodeAt(p) === 62) {
        flushText(lt)
        for (let anc = current; anc.parent; anc = anc.parent) {
          if (anc.tag === name) {
            current = anc.parent
            break
          }
        }
        i = textStart = p + 1
        continue
      }
      // Incomplete closing tag without '>': treat as literal text
      i = lt + 1
      continue
    }

    // Opening tag <name ...>
    if (!isAsciiAlpha(nextCode)) {
      i = lt + 1
      continue
    }
    let p = lt + 1
    while (p < len && isTagChar(html.charCodeAt(p))) p++
    const name = html.slice(lt + 1, p).toLowerCase()
    const attrs = Object.create(null)
    let selfClosing = false
    let closed = false

    while (p < len) {
      while (p < len && isWs(html.charCodeAt(p))) p++
      if (p >= len) break
      const ch = html.charCodeAt(p)
      if (ch === 62) { // '>'
        closed = true
        p++
        break
      }
      if (ch === 47) { // '/'
        if (html.charCodeAt(p + 1) === 62) {
          selfClosing = true
          closed = true
          p += 2
          break
        }
        p++
        continue
      }
      const keyStart = p
      while (p < len) {
        const c = html.charCodeAt(p)
        if (isWs(c) || c === 61 || c === 62 || c === 47 || c === 34 || c === 39) break
        p++
      }
      if (p === keyStart) {
        p++
        continue
      }
      const key = html.slice(keyStart, p).toLowerCase()
      while (p < len && isWs(html.charCodeAt(p))) p++
      let val = ''
      if (p < len && html.charCodeAt(p) === 61) { // '='
        p++
        while (p < len && isWs(html.charCodeAt(p))) p++
        if (p < len && (html.charCodeAt(p) === 34 || html.charCodeAt(p) === 39)) {
          const quote = html.charCodeAt(p++)
          const valStart = p
          const endQuote = html.indexOf(String.fromCharCode(quote), p)
          if (endQuote < 0) {
            val = html.slice(valStart)
            p = len
          } else {
            val = html.slice(valStart, endQuote)
            p = endQuote + 1
          }
        } else {
          // Unquoted attribute value: allows '/' and '=' until whitespace or '>'.
          const valStart = p
          while (p < len) {
            const c = html.charCodeAt(p)
            if (isWs(c) || c === 62) break
            p++
          }
          val = html.slice(valStart, p)
        }
      }
      if (!Object.hasOwn(attrs, key)) attrs[key] = decode(val)
    }

    if (!closed) {
      // No closing '>' exists in the remainder of the document; emit remaining text and stop (O(N)).
      flushText(len)
      break
    }

    flushText(lt)
    if (++count > 150000) throw Error('Too many HTML nodes')
    current = autoClose(current, name)

    if (rawTags.has(name)) {
      const close = findRawClose(html, p, name)
      const raw = html.slice(p, close ? close.start : len)
      i = textStart = close ? close.after : len
      // Skip <noscript> completely so lazy-loaded fallback <img> tags don't duplicate page lists.
      if (name === 'noscript') continue
      const child = node(name, current)
      child.attrs = attrs
      child.index = current.children.push(child)
      current.content.push(child)
      child.content.push(name === 'script' || name === 'style' ? raw : decode(raw))
      continue
    }

    const child = node(name, current)
    child.attrs = attrs
    child.index = current.children.push(child)
    current.content.push(child)
    i = textStart = p
    if (!emptyTags.has(name) && !selfClosing) {
      current = child
    }
  }
  return root
}

function textContent(element) {
  const stack = [element], out = []
  while (stack.length) {
    const item = stack.pop()
    if (typeof item === 'string') { out.push(item); continue }
    if (item === null) { out.push(' '); continue }
    if (item !== element && (item.tag === 'script' || item.tag === 'style' || item.tag === 'noscript')) continue
    const spaced = item !== element && textSpaceTags.test(item.tag)
    if (spaced) {
      out.push(' ')
      stack.push(null)
    }
    for (let i = item.content.length - 1; i >= 0; i--) stack.push(item.content[i])
  }
  return out.join('').replace(/\s+/g, ' ').trim()
}

function unescapeCss(text) {
  return text.replace(/\\(.)/g, '$1')
}

function attribute(name, op, value, caseInsensitive) {
  return el => {
    const raw = el.attrs[name]
    if (raw == null) return false
    if (!op) return true
    const actual = caseInsensitive ? raw.toLowerCase() : raw
    const target = caseInsensitive ? String(value).toLowerCase() : String(value)
    if (op === '^=') return actual.startsWith(target)
    if (op === '$=') return actual.endsWith(target)
    if (op === '*=') return actual.includes(target)
    return actual === target
  }
}

function compileSimple(selector) {
  const groups = []
  let steps = [], link = null
  const tokens = /\s*([>,+~])\s*|(\s+)|([.#]?(?:\\.|[\w-])+|\*)|\[([\w:-]+)(?:([*$^]?=)(?:"([^"]*)"|'([^']*)'|([^\]]*)))?(?:\s+([iI]))?\s*\]|:([\w-]+)(?:\(([^)]*)\))?/y
  const bad = () => { throw Error('Unsupported selector: ' + selector) }
  for (let i = 0; i < selector.length;) {
    tokens.lastIndex = i
    const m = tokens.exec(selector)
    if (!m) bad()
    i = tokens.lastIndex
    if (m[1] || m[2]) {
      if (!steps.length || link) bad()
      if (m[1] === ',') { groups.push(steps); steps = [] }
      else link = m[1] || ' '
      continue
    }
    if (link || !steps.length) { steps.push({ link, tests: [] }); link = null }
    const tests = steps.at(-1).tests
    const [, , , token, attr, op, a, b, c, flagI, pseudo, arg] = m
    if (attr) tests.push(attribute(attr.toLowerCase(), op, a ?? b ?? c, Boolean(flagI)))
    else if (token?.startsWith('.')) {
      const cls = unescapeCss(token.slice(1))
      tests.push(el => (el.attrs.class || '').split(/\s+/).includes(cls))
    } else if (token?.startsWith('#')) {
      tests.push(attribute('id', '=', unescapeCss(token.slice(1)), false))
    } else if (token) {
      const tag = unescapeCss(token).toLowerCase()
      tests.push(el => tag === '*' || el.tag === tag)
    } else if (pseudo === 'scope') {
      tests.push((el, scope) => el === scope)
    } else if (pseudo === 'first-child') {
      tests.push(el => el.index === 1)
    } else if (pseudo === 'last-child') {
      tests.push(el => el.index === el.parent?.children.length)
    } else if (pseudo === 'nth-child' && /^\d+$/.test(arg)) {
      const n = Number(arg)
      tests.push(el => el.index === n)
    } else if (pseudo === 'nth-of-type' && /^\d+$/.test(arg)) {
      const n = Number(arg)
      tests.push(el => {
        if (!el.parent) return false
        let pos = 0
        for (const sib of el.parent.children) {
          if (sib.tag === el.tag && ++pos === n) return sib === el
        }
        return false
      })
    } else if (pseudo === 'not' && arg) {
      const inner = compileSimple(arg.trim())
      tests.push((el, scope) => !inner.some(group => matches(el, scope, group, group.length - 1)))
    } else if (pseudo === 'contains' && arg) {
      const needle = arg.replace(/^['"]|['"]$/g, '')
      tests.push(el => textContent(el).includes(needle))
    } else bad()
  }
  if (!steps.length || link) bad()
  groups.push(steps)
  return groups
}

function matches(el, scope, steps, index) {
  if (!el || !steps[index].tests.every(test => test(el, scope))) return false
  if (index === 0) return true
  if (el === scope) return false
  const link = steps[index].link
  if (link === '+') return matches(el.parent?.children[el.index - 2], scope, steps, index - 1)
  if (link === '~') {
    const siblings = el.parent?.children ?? []
    for (let k = el.index - 2; k >= 0; k--) {
      if (matches(siblings[k], scope, steps, index - 1)) return true
    }
    return false
  }
  for (let p = el.parent; p; p = p.parent) {
    if (matches(p, scope, steps, index - 1)) return true
    if (link === '>' || p === scope) break
  }
  return false
}

const cache = new Map()

function getCompiled(selector) {
  selector = selector.trim()
  if (!selector) throw Error('Unsupported selector: ')
  if (!cache.has(selector)) {
    if (cache.size >= 256) cache.clear()
    cache.set(selector, compileSimple(selector))
  }
  return cache.get(selector)
}

function validateSelector(selector) {
  getCompiled(selector)
  return true
}

function select(scope, selector) {
  selector = selector.trim()
  if (selector === ':scope') return [scope]
  const groups = getCompiled(selector)
  const includeScope = selector.includes(':scope')
  const stack = includeScope ? [scope] : [...scope.children].reverse()
  const result = []
  while (stack.length) {
    const el = stack.pop()
    if (groups.some(group => matches(el, scope, group, group.length - 1))) result.push(el)
    for (let i = el.children.length - 1; i >= 0; i--) stack.push(el.children[i])
  }
  return result
}


// --- mapping.mjs ---

// A marker identifies a JSON argument, never a program to execute.
// Verify '{' or '[' immediately follows optional whitespace so earlier comments don't poison parsing.
function embedded(text, marker) {
  let from = 0
  while (from < text.length) {
    const pos = text.indexOf(marker, from)
    if (pos < 0) break
    let start = pos + marker.length
    while (start < text.length && /\s/.test(text[start])) start++
    if (text[start] !== '{' && text[start] !== '[') {
      from = pos + 1
      continue
    }
    let depth = 0, quoted = false
    for (let i = start; i < text.length; i++) {
      const ch = text[i]
      if (quoted && ch === '\\') { i++; continue }
      if (ch === '"') quoted = !quoted
      if (quoted) continue
      if (ch === '{' || ch === '[') depth++
      if ((ch === '}' || ch === ']') && --depth === 0) return JSON.parse(text.slice(start, i + 1))
    }
    throw Error('Incomplete embedded JSON')
  }
  throw Error('Embedded JSON marker missing')
}

function splitJsonPath(path) {
  const parts = []
  let current = '', bracket = 0
  for (let i = 0; i < path.length; i++) {
    const ch = path[i]
    if (ch === '[') bracket++
    else if (ch === ']' && bracket > 0) bracket--
    if (ch === '.' && bracket === 0) {
      if (current) parts.push(current)
      current = ''
    } else {
      current += ch
    }
  }
  if (current) parts.push(current)
  return parts
}

function jsonValues(scope, path, root) {
  let values = [path.startsWith('$') ? root : scope]
  for (const part of splitJsonPath(path)) {
    if (!part || part === '$') continue
    const test = part.match(/^\[([\w-]+)=([^\]]+)\]$/)
    values = values.flatMap(item => {
      if (!item || typeof item !== 'object') return []
      if (part === '*') return Object.values(item)
      if (test) {
        if (!Array.isArray(item)) return []
        return item.filter(v => v && typeof v === 'object' && Object.hasOwn(v, test[1]) && String(v[test[1]]) === test[2])
      }
      return Object.hasOwn(item, part) ? [item[part]] : []
    })
  }
  return values.flat()
}

function splitAlternatives(rule) {
  const out = []
  let cur = '', quote = '', bracket = 0
  for (let i = 0; i < rule.length; i++) {
    const ch = rule[i]
    if (quote) {
      cur += ch
      if (ch === '\\' && i + 1 < rule.length) cur += rule[++i]
      else if (ch === quote) quote = ''
      continue
    }
    if (ch === '"' || ch === "'") { quote = ch; cur += ch; continue }
    if (ch === '[') { bracket++; cur += ch; continue }
    if (ch === ']' && bracket > 0) { bracket--; cur += ch; continue }
    if (ch === '|' && bracket === 0) {
      out.push(cur)
      cur = ''
    } else {
      cur += ch
    }
  }
  out.push(cur)
  return out
}

function htmlValues(scope, selector) {
  const match = selector.match(/@([\w:-]+)$/)
  const css = match ? selector.slice(0, match.index) : selector
  const nodes = css ? select(scope, css) : [scope]
  const attr = match ? match[1].toLowerCase() : null
  return attr ? nodes.map(el => el.attrs[attr]) : nodes.map(textContent)
}

// Only these reviewed transforms can be referenced by name from data.
const transforms = {
  byline: text => text.replace(/(?:\.{3}|…)?\s*Info Auteur\s*$/i, '').replace(/\s+,/g, ',').trim(),
  plain: text => text
    .replace(/!\[[^\]]*\]\((?:[^()]+|\([^()]*\))*\)/g, '')
    .replace(/\[([^\]]+)\]\((?:[^()]+|\([^()]*\))*\)/g, '$1')
    .replace(/\*\*([^*]+)\*\*/g, '$1')
    .replace(/__([^_]+)__/g, '$1'),
}

function hasTransform(name) {
  return typeof name === 'string' && Object.hasOwn(transforms, name)
}

const regexCache = new Map()
function cachedRegex(pattern) {
  if (!regexCache.has(pattern)) {
    if (regexCache.size >= 256) regexCache.clear()
    regexCache.set(pattern, new RegExp(pattern, 'i'))
  }
  return regexCache.get(pattern)
}

function document(body, plan) {
  const json = plan.kind === 'json' || Boolean(plan.embeddedJson) || Boolean(plan.embeddedSelector)
  let root
  if (plan.embeddedSelector) {
    const htmlRoot = parseHtml(body)
    const [scriptEl] = select(htmlRoot, plan.embeddedSelector)
    if (!scriptEl) throw Error('Embedded JSON selector missing')
    root = JSON.parse(scriptEl.content.join(''))
  } else if (plan.embeddedJson) {
    root = embedded(body, plan.embeddedJson)
  } else if (json) {
    root = JSON.parse(body)
  } else {
    root = parseHtml(body)
  }

  function values(node, rule) {
    if (typeof rule === 'string') {
      for (const path of splitAlternatives(rule)) {
        const items = json ? jsonValues(node, path, root) : htmlValues(node, path)
        const found = items.filter(v => v != null && String(v).trim() !== '')
        if (found.length) return found
      }
      return []
    }
    let out
    if (rule.format) {
      let missing = false
      const result = rule.format.replace(/\{([^{}]+)\}/g, (_, field) => {
        const [value] = values(node, field)
        if (value == null) missing = true
        return value ?? ''
      })
      out = missing ? (rule.select ? values(node, rule.select) : []) : [result]
    } else {
      out = values(node, rule.select)
    }
    if (rule.pattern) {
      const re = cachedRegex(rule.pattern)
      out = out.map(v => String(v).match(re)?.[1]).filter(Boolean)
    }
    if (rule.transform) {
      if (!Object.hasOwn(transforms, rule.transform)) throw Error('Unknown transform ' + rule.transform)
      out = out.map(v => transforms[rule.transform](String(v)))
    }
    return out
  }

  return {
    items(path) {
      if (!path) return [root]
      return json ? jsonValues(root, path, root) : select(root, path)
    },
    value(rule, node = root) {
      return Array.isArray(rule) ? values(node, rule[0]) : values(node, rule)[0]
    },
    fields(rules, node = root) {
      return Object.fromEntries(Object.entries(rules).map(([key, rule]) => [key, this.value(rule, node)]))
    },
  }
}


// --- templates.mjs ---
// Pure data-only template merging for shared source families (Madara, MangaStream, etc.).

const isPlain = v => v !== null && typeof v === 'object' && !Array.isArray(v)

function deepMerge(base, override) {
  const out = {}
  for (const [k, v] of Object.entries(base)) {
    out[k] = isPlain(v) ? deepMerge(v, {}) : Array.isArray(v) ? [...v] : v
  }
  for (const [k, v] of Object.entries(override)) {
    if (v === null && isPlain(out[k])) {
      delete out[k]
    } else if (v === null) {
      delete out[k]
    } else if (isPlain(v) && isPlain(out[k])) {
      out[k] = deepMerge(out[k], v)
    } else {
      out[k] = Array.isArray(v) ? [...v] : v
    }
  }
  return out
}

function resolveDefinition(definition, templates = {}) {
  if (!isPlain(definition) || definition.extends == null) return definition
  const name = definition.extends
  if (typeof name !== 'string' || !Object.hasOwn(templates, name)) {
    const err = new Error('Unknown template ' + name)
    err.kind = 'definition'
    throw err
  }
  const { extends: _, ...rest } = definition
  const merged = deepMerge(templates[name], rest)
  // Keep explicit nullable fields like smoke.title untouched if overridden with non-null.
  return merged
}


// --- core.mjs ---
// Portable entry point. Pure-JS URL resolution is built in; the host supplies I/O.




const lists = ['popular', 'latest', 'search']
const builtInTokens = new Set(['baseUrl', 'language', 'page', 'offset', 'query', 'url', 'id'])
const forbiddenHeaders = new Set(['host', 'cookie', 'authorization', 'proxy-authorization', 'connection', 'content-length', 'transfer-encoding'])
const object = value => value !== null && typeof value === 'object' && !Array.isArray(value)
const string = value => typeof value === 'string' && value.trim().length > 0
const positive = n => Number.isSafeInteger(n) && n > 0

function validateHostOrigin(value, allowWildcard = false) {
  if (!string(value)) return false
  if (allowWildcard && /^https:\/\/\*\.[a-z0-9.-]+\.[a-z]+$/.test(value)) {
    const bare = value.slice('https://*.'.length)
    return !isPrivateHost(bare)
  }
  const match = value.match(/^https:\/\/([a-z0-9.-]+)(?::\d+)?$/)
  return Boolean(match && !isPrivateHost(match[1]))
}

function validateTemplateTokens(template, allowedTokens, check, field) {
  for (const [, name] of String(template).matchAll(/\{(\w+)\}/g)) {
    check(allowedTokens.has(name), field + ' token {' + name + '}')
  }
}

function validateRuleSelectors(rule, isJson, check, field) {
  if (typeof rule === 'string') {
    if (isJson) return
    for (const alt of splitAlternatives(rule)) {
      const match = alt.match(/@([\w:-]+)$/)
      const css = (match ? alt.slice(0, match.index) : alt).trim()
      if (css) {
        try { validateSelector(css) } catch { check(false, field + ' selector ' + css) }
      }
    }
    return
  }
  if (Array.isArray(rule)) {
    validateRuleSelectors(rule[0], isJson, check, field)
    return
  }
  if (rule.select) validateRuleSelectors(rule.select, isJson, check, field)
  if (rule.format) {
    for (const [, fieldRule] of rule.format.matchAll(/\{([^{}]+)\}/g)) {
      validateRuleSelectors(fieldRule, isJson, check, field)
    }
  }
}

function validateDefinition(d) {
  function check(condition, field) {
    if (!condition) fail('definition', 'Invalid source field ' + field)
  }
  check(d?.version === '0.1', 'version')
  check(string(d.id) && /^[a-z][a-z0-9-]*$/.test(d.id), 'id')
  check(string(d.name), 'name')
  check(string(d.language) && /^[a-z]{2}$/.test(d.language), 'language')
  check(typeof d.nsfw === 'boolean', 'nsfw')
  if (d.packageName !== undefined) check(string(d.packageName) && /^\w+(?:\.\w+)+$/.test(d.packageName), 'packageName')
  if (d.mihonId !== undefined) check(string(d.mihonId) && /^\d+$/.test(d.mihonId), 'mihonId')
  if (d.contentWarning != null) check(['safe', 'mixed', 'nsfw'].includes(d.contentWarning), 'contentWarning')
  if (d.challenge != null) check(['none', 'cloudflare', 'ddosguard', 'login'].includes(d.challenge), 'challenge')
  if (d.supportsLatest !== undefined) check(typeof d.supportsLatest === 'boolean', 'supportsLatest')
  if (d.smoke != null) check(string(d.smoke.query) && (d.smoke.title == null || string(d.smoke.title)), 'smoke')
  check(d.cookies == null || ['omit', 'session'].includes(d.cookies), 'cookies')
  check(validateHostOrigin(d.baseUrl, false), 'baseUrl')
  if (d.origins != null) check(Array.isArray(d.origins) && d.origins.every(v => validateHostOrigin(v, false)), 'origins')
  if (d.imageOrigins != null) check(Array.isArray(d.imageOrigins) && d.imageOrigins.every(v => validateHostOrigin(v, true)), 'imageOrigins')
  for (const [label, map] of [['headers', d.headers], ['imageHeaders', d.imageHeaders]]) {
    if (map == null) continue
    check(object(map), label)
    for (const [k, v] of Object.entries(map)) {
      check(string(k) && !forbiddenHeaders.has(k.toLowerCase()) && string(v), label + '.' + k)
      const allowed = label === 'imageHeaders' ? new Set(['baseUrl', 'url']) : new Set(['baseUrl'])
      validateTemplateTokens(v, allowed, check, label + '.' + k)
    }
  }
  function rule(r, field, isJson) {
    if (string(r)) {
      validateRuleSelectors(r, isJson, check, field)
      return true
    }
    if (Array.isArray(r) && r.length === 1 && !Array.isArray(r[0])) {
      return rule(r[0], field, isJson)
    }
    if (!object(r)) return false
    const hasSource = r.select !== undefined || r.format !== undefined
    if (!hasSource) return false
    if (r.select !== undefined && !string(r.select)) return false
    if (r.format !== undefined && !string(r.format)) return false
    if (r.pattern !== undefined) {
      if (!string(r.pattern)) return false
      try { new RegExp(r.pattern, 'i') } catch { check(false, field + '.pattern') }
    }
    if (r.transform !== undefined) {
      if (!hasTransform(r.transform)) check(false, field + '.transform')
    }
    validateRuleSelectors(r, isJson, check, field)
    return true
  }
  function fields(map, required, key, isJson) {
    check(object(map), key)
    for (const reqKey of required) check(Object.hasOwn(map, reqKey) && rule(map[reqKey], key + '.' + reqKey, isJson), key + '.' + reqKey)
    for (const [k, v] of Object.entries(map)) check(rule(v, key + '.' + k, isJson), key + '.' + k)
  }
  const ops = d.operations
  for (const key of [...lists, 'series', 'pages', 'chapters']) {
    const plan = key === 'chapters' ? ops?.series?.chapters : ops?.[key]
    check(object(plan) && (string(plan.url) || (key === 'chapters' && plan.url == null)), key)
    check(plan.method == null || plan.method === 'GET' || (key === 'chapters' && plan.method === 'POST' && plan.url), key + '.method')
    check(plan.kind == null || ['json', 'text'].includes(plan.kind), key + '.kind')
    if (plan.embeddedJson != null) check(string(plan.embeddedJson) && plan.kind !== 'json', key + '.embeddedJson')
    if (plan.embeddedSelector != null) {
      check(string(plan.embeddedSelector) && plan.kind !== 'json', key + '.embeddedSelector')
      try { validateSelector(plan.embeddedSelector) } catch { check(false, key + '.embeddedSelector') }
    }
    if (plan.idUrl != null) check(string(plan.idUrl) && plan.idUrl.includes('{id}'), key + '.idUrl')
    const isJson = plan.kind === 'json' || Boolean(plan.embeddedJson) || Boolean(plan.embeddedSelector)
    if (plan.total != null) check(key === 'chapters' && !plan.next && plan.url && rule(plan.total, 'chapters.total', isJson), 'chapters.total')
    if (plan.next != null) check(key === 'chapters' && rule(plan.next, 'chapters.next', isJson), 'chapters.next')
    if (plan.pageSize != null || plan.url?.includes('{offset}')) check(positive(plan.pageSize), key + '.pageSize')
    const allowedTokens = new Set(builtInTokens)
    if (plan.filters != null) {
      check(key === 'search' && object(plan.filters), 'filters')
      for (const [k, values] of Object.entries(plan.filters)) {
        check(/^[a-z]\w*$/.test(k) && !['page', 'offset', 'baseUrl', 'language', 'query'].includes(k)
          && plan.url.includes('{' + k + '}') && Array.isArray(values) && values.length && values.every(string), 'filter ' + k)
        allowedTokens.add(k)
      }
    }
    if (plan.url) validateTemplateTokens(plan.url, allowedTokens, check, key + '.url')
    for (const name of ['idPattern', 'excludeUrlPattern']) {
      if (plan[name] == null) continue
      check(string(plan[name]), name)
      try { new RegExp(plan[name]) } catch { fail('definition', 'Invalid pattern ' + name) }
    }
    if (key !== 'series') {
      check(string(plan.items), key + '.items')
      if (!isJson) {
        try { validateSelector(plan.items) } catch { check(false, key + '.items selector') }
      }
    }
    if (lists.includes(key)) fields(plan.fields ?? d.card, ['title', 'cover', 'url'], key + '.fields', isJson)
    if (key === 'series') fields(plan.fields, ['title', 'cover'], 'series.fields', isJson)
    if (key === 'chapters') fields(plan.fields, ['url'], 'chapters.fields', isJson)
    if (key === 'pages') check(rule(plan.value, 'pages.value', isJson), 'pages.value')
  }
  return d
}

function expand(template, args) {
  return template.replace(/\{(\w+)\}/g, (_, key) => {
    if (!Object.hasOwn(args, key) || args[key] == null) fail('input', 'Missing URL parameter ' + key)
    return args[key]
  })
}

function checkResponse(response, meta = {}) {
  const { status, body = '', contentType = '' } = response
  const isTextLike = !contentType || /^(?:text\/|application\/xhtml)/.test(contentType)
  const challengeBody = isTextLike &&
    /<title[^>]*>\s*(?:just a moment|ddos-guard|attention required!|checking your browser)|\/cdn-cgi\/challenge-platform\/.*orchestrate|cf[-_]chl|bot challenge not passed/i.test(body.slice(0, 65536))
  const extra = { url: response.url, method: meta.method, contentType, retryAfter: response.retryAfter, retryCode: response.retryCode }
  if ([401, 403, 503].includes(status) || challengeBody) {
    fail('challenge', 'Host review required (HTTP ' + status + ')', status, extra)
  }
  if (status === 429) fail('rate_limit', 'HTTP 429', status, extra)
  if (status < 200 || status >= 300) fail('http', 'HTTP ' + status, status, extra)
}

function wrap(fn) {
  return async (...args) => {
    try { return await fn(...args) }
    catch (e) {
      if (e.kind) throw e
      fail('parse', e instanceof SyntaxError ? 'Malformed JSON or selector' : e.message)
    }
  }
}

function createSource(definition, host = {}) {
  const d = validateDefinition(definition)
  const { baseUrl, operations: ops, id: sourceId, language, cookies = 'omit' } = d
  const origins = [baseUrl, ...(d.origins ?? [])]
  const imageOrigins = [baseUrl, ...(d.imageOrigins ?? [])]
  const resolveUrlFn = typeof host?.resolveUrl === 'function' ? host.resolveUrl : resolveUrl

  function resolve(value, base = baseUrl) {
    const url = resolveUrlFn(value, base)
    if (!origins.includes(urlOrigin(url))) fail('input', 'Unapproved document origin')
    return url
  }
  function image(value, base = baseUrl) {
    if (!string(value)) fail('parse', 'Missing image URL')
    const url = resolveUrlFn(value, base)
    const target = urlOrigin(url)
    const allowed = imageOrigins.some(entry => entry === target ||
      (entry.startsWith('https://*.') && target?.endsWith(entry.slice('https://*'.length))))
    if (!allowed) fail('input', 'Unapproved image origin ' + target)
    return url
  }
  const headers = (map, args) => Object.fromEntries(
    Object.entries(map ?? {}).map(([k, v]) => [k, expand(v, { baseUrl, ...args })])
  )
  async function load(plan, args, next, signal) {
    const url = resolve(next ?? expand(plan.url, { baseUrl, language, ...args }))
    const method = plan.method ?? 'GET'
    const response = await host.request({
      sourceId, url, origins, cookies, headers: headers(d.headers, args),
      kind: plan.kind ?? 'text', method, ...(signal ? { signal } : {}),
    })
    checkResponse(response, { method })
    return { doc: document(response.body, plan), url: resolve(response.url) }
  }
  async function listWithMeta(key, page = 1, query, filters = {}, opts = {}) {
    const plan = ops[key]
    if (!positive(page) || !Number.isSafeInteger(page * (plan.pageSize || 1))) fail('input', 'Invalid page')
    if (key === 'search' && !string(query)) fail('input', 'Expected a non-empty search string')
    if (!object(filters)) fail('input', 'Expected a filter object')
    const params = {}
    for (const [k, v] of Object.entries(filters)) {
      if (!Array.isArray(plan.filters?.[k]) || !plan.filters[k].includes(v)) fail('input', 'Unsupported filter ' + k)
      params[k] = encodeURIComponent(v)
    }
    for (const [k, values] of Object.entries(plan.filters ?? {})) params[k] ??= encodeURIComponent(values[0])
    const local = !/\{(?:offset|page)\}/.test(plan.url)
    if (local && page > 1 && !plan.pageSize) return { items: [], hasNextPage: false }
    const offset = (page - 1) * (plan.pageSize ?? 0)
    const { doc, url } = await load(plan, { ...params, query: encodeURIComponent(query?.trim() ?? ''), page, offset }, undefined, opts.signal)
    const rows = doc.items(plan.items).map(el => card(doc.fields(plan.fields ?? d.card, el),
      value => resolve(value, url), value => image(value, url)))
    const result = unique(rows)
    if (local && plan.pageSize) {
      const sliced = result.slice(offset, offset + plan.pageSize)
      return { items: sliced, hasNextPage: offset + plan.pageSize < result.length }
    }
    const hasNextPage = plan.pageSize ? rows.length >= plan.pageSize : result.length > 0 && !local
    return { items: result, hasNextPage }
  }
  async function list(key, page = 1, query, filters = {}, opts = {}) {
    return (await listWithMeta(key, page, query, filters, opts)).items
  }

  function identify(value, plan) {
    if (!string(value)) fail('input', 'Expected a URL or ID')
    const bare = plan.idUrl && !/[\\/:?#]/.test(value)
    let url = value
    try {
      if (bare) {
        const id = decodeURIComponent(value.trim())
        if (id === '.' || id === '..') fail('input', 'Invalid source ID')
        url = expand(plan.idUrl, { id: encodeURIComponent(id) })
      }
      url = resolve(url)
      const id = plan.idPattern ? new RegExp(plan.idPattern).exec(url)?.[1] : undefined
      if (plan.idPattern && !id) fail('input', 'URL does not contain a source ID')
      return { url, id: id && encodeURIComponent(decodeURIComponent(id)) }
    } catch (e) {
      if (e instanceof URIError) fail('input', 'Invalid percent encoding in source ID')
      throw e
    }
  }

  async function chapterList(plan, args, series, signal) {
    const chapters = [], visited = new Set()
    const exclude = plan.excludeUrlPattern && new RegExp(plan.excludeUrlPattern)
    let next, offset = 0
    // Follow numbered API chunks or site-provided navigation, never an open-ended crawl.
    for (let page = 1; page <= 50; page++) {
      if (signal?.aborted) fail('http', 'Aborted')
      const { doc, url } = next || plan.url ? await load(plan, { ...args, page, offset }, next, signal) : series
      if (visited.has(url)) fail('parse', 'Chapter pagination loop')
      visited.add(url)
      const rows = doc.items(plan.items)
      for (const el of rows) {
        const raw = doc.fields(plan.fields, el)
        // Skip excluded non-chapter / locked JS links BEFORE URL resolution.
        if (typeof raw.url === 'string') {
          const trimmed = raw.url.trim()
          if (exclude?.test(trimmed) || /^javascript:/i.test(trimmed)) continue
        }
        const entry = chapter(raw, value => resolve(value, url), language)
        if (!exclude?.test(entry.url)) chapters.push(entry)
      }
      offset += rows.length
      if (plan.total) {
        const rawTotal = doc.value(plan.total)
        const total = typeof rawTotal === 'boolean' || rawTotal == null ? NaN : Number(rawTotal)
        if (!Number.isSafeInteger(total) || total < 0 || (!rows.length && offset < total)) {
          fail('parse', 'Invalid chapter total or incomplete feed')
        }
        if (offset >= total) break
      } else {
        const href = plan.next && doc.value(plan.next)
        if (!href) break
        next = resolve(href, url)
        if (visited.has(next)) fail('parse', 'Chapter pagination loop')
      }
      if (page === 50) fail('parse', 'Chapter pagination exceeded 50 requests')
    }
    return unique(chapters)
  }

  async function seriesDetails(value, opts = {}) {
    const plan = ops.series
    const args = identify(value, plan)
    const result = await load(plan, args, undefined, opts.signal)
    const row = result.doc.fields(plan.fields)
    const canonicalUrl = plan.kind === 'json' ? args.url : result.url
    return { ...details(row, canonicalUrl, v => image(v, result.url), []), _rawResult: result, _args: args }
  }

  async function series(value, opts = {}) {
    const plan = ops.series
    const args = identify(value, plan)
    const result = await load(plan, args, undefined, opts.signal)
    const row = result.doc.fields(plan.fields)
    const chapters = await chapterList(plan.chapters, args, result, opts.signal)
    const canonicalUrl = plan.kind === 'json' ? args.url : result.url
    return details(row, canonicalUrl, v => image(v, result.url), chapters)
  }

  async function chapters(value, opts = {}) {
    const plan = ops.series
    const args = identify(value, plan)
    const result = plan.chapters.url ? null : await load(plan, args, undefined, opts.signal)
    return chapterList(plan.chapters, args, result, opts.signal)
  }

  async function pages(value, opts = {}) {
    const plan = ops.pages
    const { doc, url } = await load(plan, identify(value, plan), undefined, opts.signal)
    const result = doc.items(plan.items).map(el => image(doc.value(plan.value, el), url))
    if (!result.length) fail('empty', 'No page images')
    return result
  }

  function imageRequest(imageUrl, chapterUrl) {
    const url = image(imageUrl)
    const exactOrigins = [...new Set([urlOrigin(url), ...imageOrigins.filter(item => !item.includes('*'))])]
    const wildcardOrigins = imageOrigins.filter(item => item.includes('*'))
    let refererUrl
    if (chapterUrl === undefined) {
      refererUrl = baseUrl + '/'
    } else {
      if (!string(chapterUrl)) fail('input', 'Expected a valid chapter URL')
      refererUrl = resolve(chapterUrl)
    }
    const req = {
      sourceId, url, origins: exactOrigins, cookies, kind: 'image', method: 'GET',
      headers: headers(d.imageHeaders, { url: refererUrl }),
    }
    if (wildcardOrigins.length) req.originPatterns = wildcardOrigins
    return req
  }

  const searchFilters = ops.search.filters ? Object.fromEntries(Object.entries(ops.search.filters).map(([k, v]) => [k, [...v]])) : {}

  return {
    id: sourceId, name: d.name, language, nsfw: d.nsfw, baseUrl,
    mihonId: d.mihonId, packageName: d.packageName, contentWarning: d.contentWarning,
    supportsLatest: d.supportsLatest ?? true,
    challenge: d.challenge ?? 'none',
    filters: searchFilters,
    popular: wrap((page, opts) => list('popular', page, undefined, undefined, opts)),
    latest: wrap((page, opts) => list('latest', page, undefined, undefined, opts)),
    search: wrap((query, page, filters, opts) => list('search', page, query, filters, opts)),
    popularPage: wrap((page, opts) => listWithMeta('popular', page, undefined, undefined, opts)),
    latestPage: wrap((page, opts) => listWithMeta('latest', page, undefined, undefined, opts)),
    searchPage: wrap((query, page, filters, opts) => listWithMeta('search', page, query, filters, opts)),
    series: wrap(series),
    seriesDetails: wrap(async (value, opts) => {
      const { _rawResult, _args, ...publicInfo } = await seriesDetails(value, opts)
      return publicInfo
    }),
    chapters: wrap(chapters),
    pages: wrap(pages),
    imageRequest,
    probe: wrap(async (url, chapterUrl) => {
      const req = imageRequest(url, chapterUrl)
      const response = await host.request(req)
      checkResponse(response, { method: 'GET' })
      const { status, contentType, bytes } = response
      if (status !== 200 || !/^image\/[\w.+-]+$/.test(contentType) || !(bytes >= 1024)) {
        fail('image', 'Invalid first image (' + status + ', ' + contentType + ', ' + bytes + ' bytes)', status, {
          url: response.url, method: 'GET', contentType,
        })
      }
      return { status, contentType, bytes }
    }),
  }
}


// --- bridge.mjs ---
// JSON-envelope bridge so error kinds, HTTP statuses, and challenge metadata survive
// native FFI boundaries (iOS JavaScriptCore, Android QuickJS, WebView IPC).

function serializeError(error) {
  return {
    kind: error?.kind ?? 'parse',
    message: String(error?.message ?? error),
    ...(error?.status !== undefined ? { status: error.status } : {}),
    ...(error?.url !== undefined ? { url: error.url } : {}),
    ...(error?.method !== undefined ? { method: error.method } : {}),
    ...(error?.contentType !== undefined ? { contentType: error.contentType } : {}),
    ...(error?.retryAfter !== undefined ? { retryAfter: error.retryAfter } : {}),
  }
}

async function invokeSource(source, method, args = []) {
  try {
    if (!source || typeof source[method] !== 'function') {
      return { ok: false, error: { kind: 'input', message: 'Unknown source method ' + method } }
    }
    const value = await source[method](...(Array.isArray(args) ? args : []))
    return { ok: true, value }
  } catch (error) {
    return { ok: false, error: serializeError(error) }
  }
}

function createBridge(definitions, host) {
  const sources = new Map()
  for (const def of definitions) {
    const instance = createSource(def, host)
    sources.set(instance.id, instance)
  }
  return {
    list() {
      return [...sources.values()].map(s => ({
        id: s.id,
        name: s.name,
        language: s.language,
        nsfw: s.nsfw,
        baseUrl: s.baseUrl,
        mihonId: s.mihonId,
        packageName: s.packageName,
        contentWarning: s.contentWarning,
        supportsLatest: s.supportsLatest,
        challenge: s.challenge,
        filters: s.filters,
      }))
    },
    invoke(sourceId, method, args = []) {
      const source = sources.get(sourceId)
      if (!source) {
        return Promise.resolve({ ok: false, error: { kind: 'input', message: 'Unknown source ' + sourceId } })
      }
      return invokeSource(source, method, args)
    },
  }
}


// --- sync.mjs ---
// Synchronous engine runtime for embedded hosts without a Promise microtask pump
// (e.g., Android QuickJS via quickjs-android, iOS JavaScriptCore).





function wrapSync(fn) {
  return (...args) => {
    try { return fn(...args) }
    catch (e) {
      if (e?.kind) throw e
      fail('parse', e instanceof SyntaxError ? 'Malformed JSON or selector' : e?.message ?? String(e))
    }
  }
}

function createSyncSource(definition, host = {}) {
  const d = validateDefinition(definition)
  const { baseUrl, operations: ops, id: sourceId, language, cookies = 'omit' } = d
  const origins = [baseUrl, ...(d.origins ?? [])]
  const imageOrigins = [baseUrl, ...(d.imageOrigins ?? [])]
  const resolveUrlFn = typeof host?.resolveUrl === 'function' ? host.resolveUrl : resolveUrl

  function resolve(value, base = baseUrl) {
    const url = resolveUrlFn(value, base)
    if (!origins.includes(urlOrigin(url))) fail('input', 'Unapproved document origin')
    return url
  }
  function image(value, base = baseUrl) {
    if (!string(value)) fail('parse', 'Missing image URL')
    const url = resolveUrlFn(value, base)
    const target = urlOrigin(url)
    const allowed = imageOrigins.some(entry => entry === target ||
      (entry.startsWith('https://*.') && target?.endsWith(entry.slice('https://*'.length))))
    if (!allowed) fail('input', 'Unapproved image origin ' + target)
    return url
  }
  const headers = (map, args) => Object.fromEntries(
    Object.entries(map ?? {}).map(([k, v]) => [k, expand(v, { baseUrl, ...args })])
  )
  function load(plan, args, next) {
    if (typeof host?.requestSync !== 'function') {
      fail('input', 'Host does not implement requestSync')
    }
    const url = resolve(next ?? expand(plan.url, { baseUrl, language, ...args }))
    const method = plan.method ?? 'GET'
    const response = host.requestSync({
      sourceId, url, origins, cookies, headers: headers(d.headers, args),
      kind: plan.kind ?? 'text', method,
    })
    checkResponse(response, { method })
    return { doc: document(response.body, plan), url: resolve(response.url) }
  }
  function listWithMeta(key, page = 1, query, filters = {}) {
    const plan = ops[key]
    if (!positive(page) || !Number.isSafeInteger(page * (plan.pageSize || 1))) fail('input', 'Invalid page')
    if (key === 'search' && !string(query)) fail('input', 'Expected a non-empty search string')
    if (!object(filters)) fail('input', 'Expected a filter object')
    const params = {}
    for (const [k, v] of Object.entries(filters)) {
      if (!Array.isArray(plan.filters?.[k]) || !plan.filters[k].includes(v)) fail('input', 'Unsupported filter ' + k)
      params[k] = encodeURIComponent(v)
    }
    for (const [k, values] of Object.entries(plan.filters ?? {})) params[k] ??= encodeURIComponent(values[0])
    const local = !/\{(?:offset|page)\}/.test(plan.url)
    if (local && page > 1 && !plan.pageSize) return { items: [], hasNextPage: false }
    const offset = (page - 1) * (plan.pageSize ?? 0)
    const { doc, url } = load(plan, { ...params, query: encodeURIComponent(query?.trim() ?? ''), page, offset })
    const rows = doc.items(plan.items).map(el => card(doc.fields(plan.fields ?? d.card, el),
      value => resolve(value, url), value => image(value, url)))
    const result = unique(rows)
    if (local && plan.pageSize) {
      const sliced = result.slice(offset, offset + plan.pageSize)
      return { items: sliced, hasNextPage: offset + plan.pageSize < result.length }
    }
    const hasNextPage = plan.pageSize ? rows.length >= plan.pageSize : result.length > 0 && !local
    return { items: result, hasNextPage }
  }
  function list(key, page = 1, query, filters = {}) {
    return listWithMeta(key, page, query, filters).items
  }
  function identify(value, plan) {
    if (!string(value)) fail('input', 'Expected a URL or ID')
    const bare = plan.idUrl && !/[\\/:?#]/.test(value)
    let url = value
    try {
      if (bare) {
        const id = decodeURIComponent(value.trim())
        if (id === '.' || id === '..') fail('input', 'Invalid source ID')
        url = expand(plan.idUrl, { id: encodeURIComponent(id) })
      }
      url = resolve(url)
      const id = plan.idPattern ? new RegExp(plan.idPattern).exec(url)?.[1] : undefined
      if (plan.idPattern && !id) fail('input', 'URL does not contain a source ID')
      return { url, id: id && encodeURIComponent(decodeURIComponent(id)) }
    } catch (e) {
      if (e instanceof URIError) fail('input', 'Invalid percent encoding in source ID')
      throw e
    }
  }
  function chapterList(plan, args, series) {
    const chapters = [], visited = new Set()
    const exclude = plan.excludeUrlPattern && new RegExp(plan.excludeUrlPattern)
    let next, offset = 0
    for (let page = 1; page <= 50; page++) {
      const { doc, url } = next || plan.url ? load(plan, { ...args, page, offset }, next) : series
      if (visited.has(url)) fail('parse', 'Chapter pagination loop')
      visited.add(url)
      const rows = doc.items(plan.items)
      for (const el of rows) {
        const raw = doc.fields(plan.fields, el)
        if (typeof raw.url === 'string') {
          const trimmed = raw.url.trim()
          if (exclude?.test(trimmed) || /^javascript:/i.test(trimmed)) continue
        }
        const entry = chapter(raw, value => resolve(value, url), language)
        if (!exclude?.test(entry.url)) chapters.push(entry)
      }
      offset += rows.length
      if (plan.total) {
        const rawTotal = doc.value(plan.total)
        const total = typeof rawTotal === 'boolean' || rawTotal == null ? NaN : Number(rawTotal)
        if (!Number.isSafeInteger(total) || total < 0 || (!rows.length && offset < total)) {
          fail('parse', 'Invalid chapter total or incomplete feed')
        }
        if (offset >= total) break
      } else {
        const href = plan.next && doc.value(plan.next)
        if (!href) break
        next = resolve(href, url)
        if (visited.has(next)) fail('parse', 'Chapter pagination loop')
      }
      if (page === 50) fail('parse', 'Chapter pagination exceeded 50 requests')
    }
    return unique(chapters)
  }
  function seriesFull(value) {
    const plan = ops.series
    const args = identify(value, plan)
    const result = load(plan, args)
    const row = result.doc.fields(plan.fields)
    const chapters = chapterList(plan.chapters, args, result)
    const canonicalUrl = plan.kind === 'json' ? args.url : result.url
    return details(row, canonicalUrl, v => image(v, result.url), chapters)
  }
  function seriesDetailsOnly(value) {
    const plan = ops.series
    const args = identify(value, plan)
    const result = load(plan, args)
    const row = result.doc.fields(plan.fields)
    const canonicalUrl = plan.kind === 'json' ? args.url : result.url
    return details(row, canonicalUrl, v => image(v, result.url), [])
  }
  function chaptersOnly(value) {
    const plan = ops.series
    const args = identify(value, plan)
    const result = plan.chapters.url ? null : load(plan, args)
    return chapterList(plan.chapters, args, result)
  }
  function pagesOnly(value) {
    const plan = ops.pages
    const { doc, url } = load(plan, identify(value, plan))
    const result = doc.items(plan.items).map(el => image(doc.value(plan.value, el), url))
    if (!result.length) fail('empty', 'No page images')
    return result
  }
  function imageRequest(imageUrl, chapterUrl) {
    const url = image(imageUrl)
    const exactOrigins = [...new Set([urlOrigin(url), ...imageOrigins.filter(item => !item.includes('*'))])]
    const wildcardOrigins = imageOrigins.filter(item => item.includes('*'))
    let refererUrl
    if (chapterUrl === undefined) {
      refererUrl = baseUrl + '/'
    } else {
      if (!string(chapterUrl)) fail('input', 'Expected a valid chapter URL')
      refererUrl = resolve(chapterUrl)
    }
    const req = {
      sourceId, url, origins: exactOrigins, cookies, kind: 'image', method: 'GET',
      headers: headers(d.imageHeaders, { url: refererUrl }),
    }
    if (wildcardOrigins.length) req.originPatterns = wildcardOrigins
    return req
  }

  const searchFilters = ops.search.filters ? Object.fromEntries(Object.entries(ops.search.filters).map(([k, v]) => [k, [...v]])) : {}

  return {
    id: sourceId, name: d.name, language, nsfw: d.nsfw, baseUrl,
    mihonId: d.mihonId, packageName: d.packageName, contentWarning: d.contentWarning,
    supportsLatest: d.supportsLatest ?? true,
    challenge: d.challenge ?? 'none',
    filters: searchFilters,
    popular: wrapSync(page => list('popular', page)),
    latest: wrapSync(page => list('latest', page)),
    search: wrapSync((query, page, filters) => list('search', page, query, filters)),
    popularPage: wrapSync(page => listWithMeta('popular', page)),
    latestPage: wrapSync(page => listWithMeta('latest', page)),
    searchPage: wrapSync((query, page, filters) => listWithMeta('search', page, query, filters)),
    series: wrapSync(seriesFull),
    seriesDetails: wrapSync(seriesDetailsOnly),
    chapters: wrapSync(chaptersOnly),
    pages: wrapSync(pagesOnly),
    imageRequest,
    probe: wrapSync((url, chapterUrl) => {
      if (typeof host?.requestSync !== 'function') fail('input', 'Host does not implement requestSync')
      const req = imageRequest(url, chapterUrl)
      const response = host.requestSync(req)
      checkResponse(response, { method: 'GET' })
      const { status, contentType, bytes } = response
      if (status !== 200 || !/^image\/[\w.+-]+$/.test(contentType) || !(bytes >= 1024)) {
        fail('image', 'Invalid first image (' + status + ', ' + contentType + ', ' + bytes + ' bytes)', status, {
          url: response.url, method: 'GET', contentType,
        })
      }
      return { status, contentType, bytes }
    }),
  }
}

function createSyncBridge(definitions, host) {
  const sources = new Map()
  for (const def of definitions) {
    const instance = createSyncSource(def, host)
    sources.set(instance.id, instance)
  }
  return {
    list() {
      return [...sources.values()].map(s => ({
        id: s.id,
        name: s.name,
        language: s.language,
        nsfw: s.nsfw,
        baseUrl: s.baseUrl,
        mihonId: s.mihonId,
        packageName: s.packageName,
        contentWarning: s.contentWarning,
        supportsLatest: s.supportsLatest,
        challenge: s.challenge,
        filters: s.filters,
      }))
    },
    invoke(sourceId, method, args = []) {
      const source = sources.get(sourceId)
      if (!source) {
        return { ok: false, error: { kind: 'input', message: 'Unknown source ' + sourceId } }
      }
      if (typeof source[method] !== 'function') {
        return { ok: false, error: { kind: 'input', message: 'Unknown source method ' + method } }
      }
      try {
        const value = source[method](...(Array.isArray(args) ? args : []))
        return { ok: true, value }
      } catch (error) {
        return { ok: false, error: serializeError(error) }
      }
    },
  }
}

function invokeSyncJson(bridge, requestJson) {
  try {
    const req = JSON.parse(requestJson)
    if (!req || typeof req !== 'object') {
      return JSON.stringify({ ok: false, error: { kind: 'input', message: 'Invalid request payload' } })
    }
    return JSON.stringify(bridge.invoke(req.sourceId, req.method, req.args ?? []))
  } catch (error) {
    return JSON.stringify({ ok: false, error: serializeError(error) })
  }
}


globalScope.MangaEngine = {
  bundledTemplates,
  resolveUrl,
  isPrivateHost,
  validateDefinition,
  resolveDefinition,
  createSource,
  createBridge,
  invokeSource,
  createSyncSource,
  createSyncBridge,
  invokeSyncJson,
};
})(typeof globalThis !== 'undefined' ? globalThis : this);
