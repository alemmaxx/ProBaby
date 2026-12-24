# stand-in for ToyyibPay in the automatic test: a bill is unpaid until /pay is opened
import http.server, urllib.parse, json
paid = set(); last = {}; made = []; mode = {}
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def out(self, s): self.send_response(200); self.end_headers(); self.wfile.write(s.encode())
    def do_GET(self):
        if self.path == '/pay': paid.add('bill1'); self.out('ok')
        elif self.path == '/noqr': mode['noqr'] = 1; self.out('ok')
        elif self.path == '/last': self.out(json.dumps(last))
        else: self.out('bill page')
    def do_POST(self):
        q = dict(urllib.parse.parse_qsl(self.rfile.read(int(self.headers['Content-Length'])).decode()))
        if 'createBill' in self.path and mode.get('noqr') and 'enableDuitNowQR' in q: self.out('{"status":"error","msg":"DuitNow QR is not activated for your account."}')
        elif 'createBill' in self.path: last.update(q); made.append(1); self.out('[{"BillCode":"bill%d"}]' % len(made))
        else: self.out(json.dumps([{"billpaymentStatus": "1", "billpaymentInvoiceNo": "TP1"}] if q.get('billCode') in paid else "No data found!"))
http.server.ThreadingHTTPServer(('0.0.0.0', 8091), H).serve_forever()
