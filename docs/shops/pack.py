"""将本地页面、商品表和原创插图封装为可独立打开的离线 HTML。"""
from pathlib import Path
from base64 import b64encode
from hashlib import sha256
import sys

ROOT = Path(__file__).resolve().parent

def pack():
    html = (ROOT / 'index.html').read_text('utf8')
    css = (ROOT / 'ui.css').read_text('utf8')
    hashes = []
    replacements = {}
    font = ROOT / 'font' / 'pixel.woff2'
    replacements['url(font/pixel.woff2)'] = 'url(data:font/woff2;base64,' + b64encode(font.read_bytes()).decode('ascii') + ')'
    license_text = (font.parent / 'OFL.txt').read_text('utf8')
    css = '/*\n' + license_text + '\n*/\n' + css
    for p in sorted((ROOT / 'art').glob('*.png')):
        replacements['url(art/' + p.name + ')'] = 'url(data:image/png;base64,' + b64encode(p.read_bytes()).decode('ascii') + ')'
    def inline(text):
        for f, url in replacements.items():
            text = text.replace(f, url)
        return text
    html = html.replace('<link rel="stylesheet" href="ui.css">', '<style>' + inline(css) + '</style>')
    for name in ['catalog', 'art', 'weapons', 'supply', 'shop']:
        script = inline((ROOT / (name + '.js')).read_text('utf8'))
        if '</script' in script.lower():
            raise ValueError(name)
        hashes.append("'sha256-" + b64encode(sha256(script.encode()).digest()).decode('ascii') + "'")
        html = html.replace(f'<script src="{name}.js"></script>', '<script>' + script + '</script>')
    html = html.replace("script-src 'self'", 'script-src ' + ' '.join(hashes))
    if ('url(art/' in html or '<script src=' in html or html.count('data:image/png;base64,') != 3
            or html.count('data:font/woff2;base64,') != 1 or html.count('<script>') != 5):
        raise ValueError("页面仍有外部依赖")
    return html.encode('utf8')

if __name__ == '__main__':
    out = Path(sys.argv[1]) if len(sys.argv)>1 else ROOT.parents[1]/'build'/'归航贸易-三店与空投.html'
    out.parent.mkdir(exist_ok=True, parents=True)
    data = pack()
    out.write_bytes(data)
    if out.read_bytes() != data:
        raise IOError(out)
    print(out, len(data), sha256(data).hexdigest())
