// Paid / subscription networks. Free links to these in public lists are almost always
// unofficial restreams, which we do not want to distribute. Edit freely.
export const PAID_NETWORKS = [
  /\bbein\b/i,
  /\bosn\b/i,
  /\bhbo\b/i,
  /\bcinemax\b/i,
  /\bstarz\b/i,
  /\bshowtime\b/i,
  /\bsky (sports?|cinema|atlantic|max|showcase|comedy|witness)\b/i,
  /\bdazn\b/i,
  /\bespn\b/i,
  /\beurosport\b/i,
  /\bsetanta\b/i,
  /\bsupersport\b/i,
  /\bssc( sports)?\b/i,
  /\btnt sports\b/i,
  /\bfox sports [0-9]\b/i,
  /\bcanal\+/i,
  /\bcartoon network\b/i,
  /\bcartoonito\b/i,
  /\bnickelodeon\b/i,
  /\bnick jr\b/i,
  /\bnicktoons\b/i,
  /\bdisney\b/i,
  /\bstar (world|movies|life|sports|gold|plus)\b/i,
  /\bnational geographic\b/i,
  /\bnat geo\b/i,
  /\bdiscovery\b/i,
  /\banimal planet\b/i,
  /\btlc\b/i,
  /^(viasat )?history( [0-9]| hd| channel)?$/i,
  /\bamc\b/i,
  /\bwarner (tv|channel)\b/i,
  /\bparamount network\b/i,
  /\brotana (cinema|drama|aflam)\b/i,
  /\bart (aflam|hekayat|cinema)\b/i,
  /\bmbc\+/i,
  /\bshahid\b/i,
];

// Official free (ad-supported) versions of some of those brands are fine.
export const OFFICIAL_FREE = [/\bpluto\b/i, /\bxtra\b/i, /\bpicks\b/i, /\bfree\b/i, /\bfast\b/i];

// Hosts of legitimate free streaming services.
export const OFFICIAL_HOSTS =
  /(pluto\.tv|samsung|roku|xumo|amagi|wurl|tubi|stirr|plex\.tv|redbox|vizio|lg-channels|rakuten)/i;

/** True when a channel looks like an unofficial restream of a paid network. */
export function isPaidRestream(name, urls) {
  if (!PAID_NETWORKS.some((re) => re.test(name))) return false;
  if (OFFICIAL_FREE.some((re) => re.test(name))) return false;
  if (urls.length && urls.every((u) => OFFICIAL_HOSTS.test(u))) return false;
  return true;
}
