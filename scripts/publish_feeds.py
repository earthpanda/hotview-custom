import argparse
from datetime import datetime, timezone
import gzip
from html import escape, unescape
import json
from pathlib import Path
import time
from urllib.parse import urlsplit
from urllib.request import Request, urlopen
from xml.etree import ElementTree


HOTLISTS = {
    'toutiao': '今日头条', 'baidu': '百度热搜', 'wallstreetcn-hot': '华尔街见闻',
    'thepaper': '澎湃新闻', 'bilibili-hot-search': '哔哩哔哩热搜',
    'cls-hot': '财联社热门', 'ifeng': '凤凰网', 'tieba': '贴吧',
    'weibo': '微博', 'douyin': '抖音', 'zhihu': '知乎',
}
FEEDS = {
    'hacker-news': ('Hacker News', 'https://hnrss.org/frontpage'),
    'yahoo-finance': ('Yahoo Finance', 'https://finance.yahoo.com/news/rssindex'),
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


def rss(url):
    root = ElementTree.fromstring(fetch(url, 'application/rss+xml, application/xml'))
    if root.tag != 'rss':
        raise ValueError('Expected an RSS feed')
    items = [item(row.findtext('title'), row.findtext('link'), publishedAt=row.findtext('pubDate'))
             for row in root.findall('./channel/item')]
    return 'success', None, items


def collect():
    sources = []
    jobs = [(source, name, 'hotlist', source) for source, name in HOTLISTS.items()]
    jobs.extend((source, name, 'rss', url) for source, (name, url) in FEEDS.items())
    for index, (source, name, kind, address) in enumerate(jobs):
        if index:
            time.sleep(2)
        try:
            status, updated, rows = hotlist(address) if kind == 'hotlist' else rss(address)
            items = [row for row in rows if row is not None]
        except (OSError, ValueError, KeyError, TypeError, AttributeError, ElementTree.ParseError) as error:
            print(f'{source}: {error}', flush=True)
            status, updated, items = 'failed', None, []
        print(f'{source}: {status}, {len(items)} items', flush=True)
        sources.append({'id': source, 'name': name, 'type': kind, 'status': status,
                        'updatedTime': updated, 'items': items})
    if not any(source['items'] for source in sources):
        raise RuntimeError('No feed items collected. Keep the previous deployment.')
    return {'schemaVersion': 1, 'generatedAt': datetime.now(timezone.utc).isoformat(), 'sources': sources}


def render_page(snapshot):
    sections = []
    for source in snapshot['sources']:
        links = ''.join(f'<li><a href="{escape(row["url"])}">{escape(row["title"])}</a></li>'
                        for row in source['items'])
        sections.append(f'<section><h2>{escape(source["name"])}</h2>'
                        f'<p>{source["status"]} · {len(source["items"])}</p><ol>{links}</ol></section>')
    return ('<!doctype html><html lang="zh-CN"><meta charset="utf-8">'
            '<meta name="viewport" content="width=device-width, initial-scale=1">'
            '<title>热榜视界</title><h1>热榜视界</h1>'
            f'<p>{snapshot["generatedAt"]} · <a href="latest.json">JSON</a></p>'
            f'{"".join(sections)}</html>')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('output', type=Path)
    output = parser.parse_args().output
    snapshot = collect()
    output.mkdir(parents=True, exist_ok=True)
    for name, content in (
        ('latest.json', json.dumps(snapshot, ensure_ascii=False, separators=(',', ':'))),
        ('index.html', render_page(snapshot)),
    ):
        body = content.encode('utf-8')
        (output / name).write_bytes(body)
        print(f'{name}: {len(body)} bytes, gzip estimate {len(gzip.compress(body))} bytes')


if __name__ == '__main__':
    main()
