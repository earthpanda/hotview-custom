from datetime import datetime, timezone
from email.utils import parsedate_to_datetime
from zoneinfo import ZoneInfo


SITE_ZONE = 'Asia/Shanghai'
MAX_ITEMS = 500
CLIENT_ITEM_FIELDS = ('title', 'url', 'rank', 'publishedAt', 'firstSeenAt', 'imageUrl')


def parse_time(value):
    if isinstance(value, str) and value:
        try:
            stamp = datetime.fromisoformat(value)
        except ValueError:
            try:
                stamp = parsedate_to_datetime(value)
            except (ValueError, TypeError, OverflowError):
                return None
        if stamp.tzinfo is not None:
            return stamp.astimezone(timezone.utc)
    return None


def source_time(source, generated):
    updated = source.get('updatedTime')
    if isinstance(updated, (int, float)) and updated > 0:
        try:
            return min(generated, datetime.fromtimestamp(updated / 1000, timezone.utc))
        except (ValueError, OverflowError, OSError):
            pass
    return generated


def retain_daily(snapshot, previous=None):
    generated = parse_time(snapshot['generatedAt'])
    if generated is None:
        raise ValueError('Expected a timezone-aware generatedAt timestamp')
    site_zone = ZoneInfo(SITE_ZONE)
    today = generated.astimezone(site_zone).date()
    previous_generated = parse_time(previous['generatedAt']) if previous else None
    previous_sources = {source['id']: source for source in previous['sources']} if previous else {}
    candidates = {}
    for source in snapshot['sources']:
        old_source = previous_sources.get(source['id'])
        if old_source and previous_generated:
            merge_source(candidates, old_source, previous_generated, today, site_zone)
        merge_source(candidates, source, generated, today, site_zone)

    newest = sorted(candidates.values(), key=lambda entry: entry[0], reverse=True)[:MAX_ITEMS]
    by_source = {source['id']: [] for source in snapshot['sources']}
    snapshot['items'] = []
    for _, _, source_id, item in newest:
        by_source[source_id].append(item)
        snapshot['items'].append({**item, 'sourceId': source_id})
    for source in snapshot['sources']:
        source['items'] = by_source[source['id']]
    snapshot['retention'] = {'timezone': SITE_ZONE, 'date': today.isoformat(), 'maxItems': MAX_ITEMS}
    return snapshot


def merge_source(candidates, source, generated, today, site_zone):
    observed = source_time(source, generated)
    for row in source['items']:
        seen = parse_time(row.get('lastSeenAt')) or observed
        published = parse_time(row.get('publishedAt'))
        date_stamp = published or seen
        if date_stamp > generated or date_stamp.astimezone(site_zone).date() != today:
            continue
        first = published or parse_time(row.get('firstSeenAt')) or seen
        key = (source['id'], row['url'])
        prior = candidates.get(key)
        if prior:
            first = min(first, prior[0])
            if prior[1] > seen:
                seen, row = prior[1], prior[3]
        item = {**row, 'firstSeenAt': first.isoformat(), 'lastSeenAt': seen.isoformat()}
        candidates[key] = (first, seen, source['id'], item)


def build_client_feed(snapshot):
    return {
        'schemaVersion': snapshot['schemaVersion'],
        'generatedAt': snapshot['generatedAt'],
        'retention': snapshot['retention'],
        'sources': [
            {'id': source['id'], 'name': source['name'],
             'items': [{field: row[field] for field in CLIENT_ITEM_FIELDS if field in row}
                       for row in source['items']]}
            for source in snapshot['sources']
        ],
    }
