import argparse
from datetime import datetime, timezone
import gzip
from html import escape, unescape
import json
from pathlib import Path
import time
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

from retain_feeds import build_client_feed, retain_daily


HOTLISTS = {
    'ifeng': '凤凰网',
    'wallstreetcn-hot': '华尔街见闻',
    'cls-hot': '财联社热门',
    'thepaper': '澎湃新闻',
    'zhihu': '知乎',
    'baidu': '百度热搜',
    'toutiao': '今日头条',
    'tieba': '贴吧',
}


def fetch(url, accept):
    request = Request(url, headers={'User-Agent': 'Mozilla/5.0', 'Accept': accept})
    with urlopen(request, timeout=12) as response:
        return response.read()


def item(title, url, **fields):
    url = unescape(url or '').strip()
    title = (title or '').strip()
    if title and urlsplit(url).scheme in ('https', 'http') and urlsplit(url).hostname:
        return {'title': title, 'url': url, **fields}
    return None


def hotlist(source):
    data = json.loads(fetch(f'https://newsnow.busiyi.world/api/s?id={source}&latest', 'application/json'))
    if data['id'] != source or data['status'] not in ('success', 'cache'):
        raise ValueError('Unexpected hotlist response')
    items = [item(row.get('title'), row.get('url') or row.get('mobileUrl'), rank=rank)
             for rank, row in enumerate(data['items'], 1)]
    return data['status'], data.get('updatedTime'), items


def collect(allow_empty=False):
    sources = []
    for index, (source, name) in enumerate(HOTLISTS.items()):
        if index:
            time.sleep(2)
        try:
            status, updated, rows = hotlist(source)
            items = [row for row in rows if row is not None]
        except (OSError, ValueError, KeyError, TypeError, AttributeError) as error:
            print(f'{source}: {error}', flush=True)
            status, updated, items = 'failed', None, []
        print(f'{source}: {status}, {len(items)} items', flush=True)
        sources.append({'id': source, 'name': name, 'type': 'hotlist', 'status': status,
                        'updatedTime': updated, 'items': items})
    if not allow_empty and not any(source['items'] for source in sources):
        raise RuntimeError('No feed items collected. Keep the previous deployment.')
    return {'schemaVersion': 1, 'generatedAt': datetime.now(timezone.utc).isoformat(),
            'sources': sources}


def render_page(snapshot):
    sections = []
    for source in snapshot['sources']:
        links = ''.join(f'<li><a href="{escape(row["url"])}">{escape(row["title"])}</a></li>'
                        for row in source['items'])
        sections.append(f'<section><h2>{escape(source["name"])}</h2>'
                        f'<p>{source["status"]} · {len(source["items"])}</p><ol>{links}</ol></section>')
    return ('<!doctype html><html lang="zh-CN"><meta charset="utf-8">'
            '<meta name="viewport" content="width=device-width, initial-scale=1">'
            '<title>今日热搜</title><h1>今日热搜</h1>'
            f'<p>{snapshot["generatedAt"]} · <a href="latest.json">JSON</a></p>'
            f'{"".join(sections)}</html>')


def read_previous(url):
    try:
        snapshot = json.loads(fetch(url, 'application/json'))
    except HTTPError as error:
        if error.code == 404:
            return None
        raise
    if snapshot.get('schemaVersion') != 1 or not isinstance(snapshot.get('sources'), list):
        raise ValueError('Unsupported previous snapshot')
    return snapshot


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('output', type=Path)
    parser.add_argument('--input', type=Path, help='Read a JSON snapshot without fetching feed sources')
    parser.add_argument('--previous-url', help='Read the last published snapshot before merging')
    args = parser.parse_args()
    output = args.output
    previous = read_previous(args.previous_url) if args.previous_url else None
    current = json.loads(args.input.read_text(encoding='utf-8')) if args.input else collect(previous is not None)
    current['sources'] = [source for source in current['sources'] if source['id'] in HOTLISTS]
    snapshot = retain_daily(current, previous)
    output.mkdir(parents=True, exist_ok=True)
    for name, content in (
        ('latest.json', json.dumps(snapshot, ensure_ascii=False, separators=(',', ':'))),
        ('client.json', json.dumps(build_client_feed(snapshot), ensure_ascii=False, separators=(',', ':'))),
        ('index.html', render_page(snapshot)),
    ):
        body = content.encode('utf-8')
        (output / name).write_bytes(body)
        print(f'{name}: {len(body)} bytes, gzip estimate {len(gzip.compress(body))} bytes')


if __name__ == '__main__':
    main()
