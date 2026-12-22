#!/usr/bin/env python3
"""Print the RBAC documentation tables (docs/rbac/README.md, sections 4 and 5) from the code.

Usage:  python scripts/rbac_doc_tables.py catalog|matrix|endpoints
Reads security/Perm.java, enums/rbac/PermissionCode.java, security/RolePermissions.java and the
@PreAuthorize annotations of every controller. Paste the output into the README when they change.
"""
"""Parse controllers: yields dicts with controller, method, http, path, expr."""
import re, os, sys, glob
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
CDIR = ROOT + '/src/main/java/com/wheelshiftpro/controller'
MAP = {'GetMapping':'GET','PostMapping':'POST','PutMapping':'PUT','DeleteMapping':'DELETE','PatchMapping':'PATCH'}

def ann_args(text, i):
    # text[i] == '(' ; return content until matching paren
    depth=0; j=i; ins=False
    while j < len(text):
        c=text[j]
        if c=='"' and text[j-1]!=chr(92): ins = not ins
        elif not ins:
            if c=='(': depth+=1
            elif c==')':
                depth-=1
                if depth==0: return text[i+1:j], j+1
        j+=1
    raise Exception('unbalanced')

def first_path(args):
    if args is None: return ''
    m = re.search(r'"([^"]*)"', args)
    return m.group(1) if m else ''

def parse_file(path):
    src = open(path, encoding='utf-8').read()
    cls = re.search(r'public class (\w+)', src)
    if not cls: return []
    cname = cls.group(1)
    head = src[:cls.start()]
    base = ''
    m = re.search(r'@RequestMapping\(', head)
    if m: base = first_path(ann_args(head, m.end()-1)[0])
    cexpr = None
    m = re.search(r'@PreAuthorize\(', head)
    if m: cexpr = re.search(r'"(.*)"', ann_args(head, m.end()-1)[0], re.S).group(1)
    body = src[cls.end():]
    out = []
    # tokenize annotations sequentially
    pos = 0; pending = []
    pat = re.compile(r'@(\w+)|public\s+[\w<>\[\], ?]+?\s+(\w+)\s*\(', re.S)
    while True:
        m = pat.search(body, pos)
        if not m: break
        if m.group(1):
            name = m.group(1); end = m.end(); args=None
            if end < len(body) and body[end] == '(':
                args, end = ann_args(body, end)
            pending.append((name, args)); pos = end
        else:
            mname = m.group(2); pos = m.end()
            http=None; p=''; expr=None
            for n,a in pending:
                if n in MAP: http = MAP[n]; p = first_path(a)
                if n == 'RequestMapping': http = 'ANY'; p = first_path(a)
                if n == 'PreAuthorize': expr = re.search(r'"(.*)"', a, re.S).group(1)
            pending = []
            if http:
                out.append(dict(controller=cname, method=mname, http=http, path='/'.join(x for x in (base.rstrip('/'), p.lstrip('/')) if x) if p else base,
                                expr=expr if expr is not None else cexpr, own=expr is not None, file=path))
    return out

def all_endpoints():
    res = []
    for f in sorted(glob.glob(CDIR + '/**/*.java', recursive=True)):
        res += parse_file(f)
    return res


J = ROOT + '/src/main/java/com/wheelshiftpro/'
perm_src = open(J + 'security/Perm.java', encoding='utf-8').read()
CONST = dict(re.findall(r'public static final String (\w+) = "([^"]+)";', perm_src))
enum_src = open(J + 'enums/rbac/PermissionCode.java', encoding='utf-8').read()
CAT = re.findall(r'^ +([A-Z_]+)[(]Perm[.][A-Z_]+, "([^"]+)", "([^"]*)"[)]', enum_src, re.M)  # name, group, desc
rp = open(J + 'security/RolePermissions.java', encoding='utf-8').read()
ROLES = ['SUPER_ADMIN', 'ADMIN', 'SALES', 'INSPECTOR', 'FINANCE', 'STORE_MANAGER']
ABBR = {'SUPER_ADMIN': 'SA', 'ADMIN': 'AD', 'SALES': 'SL', 'INSPECTOR': 'IN', 'FINANCE': 'FI', 'STORE_MANAGER': 'SM'}
matrix = {'SUPER_ADMIN': {n for n, _, _ in CAT}}
for role, body in re.findall(r'MATRIX\.put\(RoleType\.(\w+), set\((.*?)\)\);', rp, re.S):
    matrix[role] = set(re.findall(r'\b[A-Z][A-Z_]+\b', body))
code = {n: CONST[n] for n, _, _ in CAT}

def catalog_table():
    out = ['| Permission | Group | Description |', '|---|---|---|']
    for n, g, d in CAT:
        out.append(f'| `{code[n]}` | {g} | {d} |')
    return '\n'.join(out)

def matrix_table():
    out = ['| Permission | ' + ' | '.join(ABBR[r] for r in ROLES) + ' |', '|---|' + ':-:|' * len(ROLES)]
    for n, g, d in CAT:
        out.append(f'| `{code[n]}` | ' + ' | '.join('✓' if n in matrix[r] else '' for r in ROLES) + ' |')
    out.append('| **Total** | ' + ' | '.join(str(len(matrix[r])) for r in ROLES) + ' |')
    return '\n'.join(out)

MODULE = {'Car': 'Cars', 'Motorcycle': 'Motorcycles', 'CarModel': 'Vehicle models', 'MotorcycleModel': 'Vehicle models',
          'StorageLocation': 'Storage locations', 'CarInspection': 'Inspections', 'MotorcycleInspection': 'Inspections',
          'Client': 'Clients', 'Inquiry': 'Inquiries', 'LeadScoring': 'Inquiries', 'Reservation': 'Reservations', 'Sale': 'Sales',
          'FinancialTransaction': 'Financial transactions', 'Employee': 'Employees', 'Task': 'Tasks', 'Event': 'Events',
          'FileStorage': 'Files', 'Dashboard': 'Dashboards', 'Notification': 'Notifications', 'PushDevice': 'Notifications', 'NotificationPreference': 'Notifications',
          'NotificationTemplate': 'Notifications', 'AuditLog': 'Audit logs', 'Meta': 'Reference data', 'Recommendation': 'Recommendations',
          'Auth': 'Authentication', 'Role': 'RBAC administration', 'Permission': 'RBAC administration', 'EmployeeRole': 'RBAC administration',
          'EmployeePermission': 'RBAC administration', 'DataScope': 'RBAC administration', 'ResourceACL': 'RBAC administration'}
ORDER = ['Authentication', 'Cars', 'Motorcycles', 'Vehicle models', 'Storage locations', 'Inspections', 'Clients', 'Inquiries',
         'Reservations', 'Sales', 'Financial transactions', 'Employees', 'Tasks', 'Events', 'Files', 'Dashboards', 'Notifications',
         'Audit logs', 'Reference data', 'Recommendations', 'RBAC administration']

def gate(expr):
    if expr is None:
        return 'public (URL rules)', ''
    e = re.sub(r"'\" [+] Perm[.]([A-Z_]+) [+] \"'", lambda m: "'" + CONST[m.group(1)] + "'", expr)
    if e.strip() == 'isAuthenticated()':
        return 'signed-in (self-service)', ''
    perms = re.findall(r"hasAuthority[(]'([^']+)'[)]", e)
    acl = re.search(r"@recordAccess[.]can(Read|Write)[(]'([A-Z]+)'", e)
    return ', '.join('`' + p + '`' for p in perms), ('ACL ' + acl.group(1).upper() + ' on ' + acl.group(2) if acl else '')

def endpoints_table():
    rows = {}
    for ep in all_endpoints():
        mod = MODULE[ep['controller'][:-len('Controller')]]
        p, acl = gate(ep['expr'])
        if ep['expr'] is None:
            p = {'login': 'public', 'refresh': 'public (refresh token in the body)', 'logout': 'public', 'forgotPassword': 'public', 'resetPassword': 'public (token from the email)', 'validateSession': 'public', 'downloadFileWithSignature': 'public (signed, expiring URL)'}.get(ep['method'], 'signed-in (self-service, token checked in the controller)')
        roles = ''
        if p.startswith('`'):
            names = [n for n, c in code.items() if f'`{c}`' == p]
            if names:
                roles = ', '.join(ABBR[r] for r in ROLES if names[0] in matrix[r])
        elif p.startswith('signed'):
            roles = 'all'
        roles = 'all' if roles == 'SA, AD, SL, IN, FI, SM' else roles
        rows.setdefault(mod, []).append(f"| `{ep['http']} {ep['path'].replace('/api/v1', '')}` | {p} | {acl} | {roles} |")
    out = []
    for mod in ORDER:
        if mod not in rows: continue
        out += [f'#### {mod}', '', '| Endpoint | Permission | Or (record ACL) | Roles by default |', '|---|---|---|---|'] + rows[mod] + ['']
    return '\n'.join(out)

if __name__ == '__main__':
    what = sys.argv[1] if len(sys.argv) > 1 else 'endpoints'
    print({'catalog': catalog_table, 'matrix': matrix_table, 'endpoints': endpoints_table}[what]())
