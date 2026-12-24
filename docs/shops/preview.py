"""在本机预览三店，单文件模式只提供已经打包的 HTML。"""
from argparse import ArgumentParser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent
FILES = ('index.html', 'ui.css', 'art.js', 'catalog.js', 'weapons.js', 'supply.js', 'shop.js',
         'art/optics.png', 'art/salvage.png', 'art/merchants.png', 'font/pixel.woff2')
TYPES = {'.html': 'text/html; charset=utf-8', '.css': 'text/css; charset=utf-8',
         '.png': 'image/png', '.js': 'text/javascript; charset=utf-8', '.woff2': 'font/woff2'}


class Preview(BaseHTTPRequestHandler):
    def serve(self, body):
        host = self.headers.get('Host')
        port = self.server.server_port
        path = urlsplit(self.path).path
        file = self.server.files.get('/index.html' if path == '/' else path)
        if host not in (f'127.0.0.1:{port}', f'localhost:{port}') or not file:
            self.send_error(404)
            return
        try:
            data = file.read_bytes()
        except OSError:
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header('Content-Type', TYPES[file.suffix])
        self.send_header('Content-Length', str(len(data)))
        self.send_header('Cache-Control', 'no-store')
        self.end_headers()
        if body:
            self.wfile.write(data)

    def do_GET(self):
        self.serve(True)

    def do_HEAD(self):
        self.serve(False)


if __name__ == '__main__':
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('--packed', action='store_true', help='打开单文件离线版')
    args = parser.parse_args()
    if args.packed:
        packed = ROOT.parents[1] / 'build' / '归航贸易-三店与空投.html'
        if not packed.is_file():
            parser.error('请先运行 pack.py')
        files = {'/index.html': packed}
    else:
        files = {'/' + name: ROOT / name for name in FILES}
    with ThreadingHTTPServer(('127.0.0.1', 39515 if args.packed else 39514), Preview) as server:
        server.files = files
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
