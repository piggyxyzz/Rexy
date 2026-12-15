# Discover recommendation rules

Discover uses only the local library and Rexy's persisted listening events. A meaningful play retains the shared 5-second floor, 30-second ceiling, and half-track threshold rounded up to the millisecond. Unknown duration requires 30 seconds. There is no installation-age condition. A restored event can contribute on the first launch after restore.

## Common evidence

- A track is unheard if no valid event exists. It is sampled if every session is under five seconds, partially heard if it has a non-sample session but no meaningful play, and substantially heard once it has a meaningful play.
- A strong meaningful session has an explicit selection or replay, a recorded natural end, at least 60 seconds of actual listening, or at least 50% measured single-session content coverage. An unavailable coverage signal contributes zero to the ranking bonus. Historical end flags can establish an end boundary without establishing coverage or intent.
- A track is withheld after explicit skips below the meaningful threshold on at least two distinct UTC dates in the last 42 days, both after its latest meaningful listen. One skip, a queue change, or an interruption does not qualify. For a skip lacking an end timestamp, the recorded session start is used.
- Recent detailed evidence covers sessions started in the last 120 days. Lifetime summaries still supply total meaningful plays and exposure. The latest known meaningful time takes the newer of a measured meaningful timestamp and a recorded meaningful session start. The last exposure includes samples, with the session start used where a later timestamp is unavailable.

## More from Artist

- An artist qualifies with one strong meaningful session in the past 14 days, or two meaningful sessions in the past 42 days with at least one in the past 28 days. Both sessions may be on the same song. Automatic repeats do not count toward artist affinity.
- Each contributing session scores 1 point plus actual listening seconds divided by 120, capped at 1 extra point. It adds up to 0.75 points for measured coverage, 0.75 for explicit selection, or 1 for manual replay. Per artist and UTC date, the total is capped at 4 before decay. Each completed week of age halves the day's score, using its newest contributing session. Artists sort by summed score, latest meaningful session, then stable artist key.
- Candidates must be unheard, sampled, or partially heard and pass the repeated-skip rule. They sort by those three tiers, least total actual listening, then stable song key. The rail is hidden if no eligible artist has a suitable candidate.
- Artist matching uses a single cached, valid MusicBrainz artist ID when its artist credit agrees with the displayed name. Matching IDs can join verified aliases. Otherwise matching uses the normalized full credit, without fuzzy matching or splitting collaborations. Unverified names can join a single unambiguous verified group. Conflicting verified IDs stay separate and ambiguous unverified tracks are withheld. Unknown and compilation credits do not form artist groups.

## Rediscover

- The track must have a prior meaningful play supported by at least two lifetime meaningful sessions or one strong meaningful session in the detailed history window. Its last meaningful listen must be old enough and its last exposure must also be quiet. Fresh libraries and unheard songs cannot qualify.
- With at least three distinct UTC dates of meaningful listening in the detailed window, Rexy uses the median gap between the most recent five dates at most, keeping the last session on each date. The inactivity window is twice that gap with a three-day minimum. With fewer dates, the fallback is 14 days. The exposure cooldown is half the inactivity window with a three-day minimum. A recent sample can suppress Rediscover without becoming a meaningful play.
- Ranking adds one point per completed inactivity window, capped at 3, plus 0.35 per lifetime meaningful play, capped at four plays, and up to 0.5 for measured best-session coverage. Ties use the newer latest meaningful listen and then stable song key. The rail hides when nobody qualifies.

## Deep Listens and presentation

- A candidate must be at least six minutes long and have either its own recent long-track engagement or a shared artist identity with an engaged long track. Long-track engagement is a meaningful session in the past 42 days with at least two minutes of actual listening or 50% measured coverage. Automatic repeats and sessions known to have occurred on a shorter recording do not establish this signal. A single relevant candidate is enough.
- Deep Listens orders candidates by exploration tier, presence of their own recent long-track engagement, then stable song key. It remains separate from artist and Rediscover eligibility.
- Most Played appears when a current-library track has two meaningful plays in the last 30 days. It still ranks by count, then latest qualifying play and stable song key, and it does not gate recommendations. The three recommendation rails are ranked independently. Each can show up to 12 tracks. A representative is reserved for each eligible rail before filling remaining slots, starting with the smallest candidate pool and using screen order for ties. Rails also prefer alternatives to the six visible Most Played tracks. A rail with no unused choice keeps one shared representative.
- Results use stable keys rather than shuffled order. Discover recomputes on library changes, persisted listening updates, and hourly time boundaries while open. Time-only updates reuse the last statistics snapshot. A statistics failure retains previously available recommendations while retrying, and a fresh failure is distinct from insufficient evidence. Most Played alone has an Explore your library action when recommendation statistics are available.
