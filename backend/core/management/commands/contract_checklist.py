"""Print a checklist for every endpoint in docs/api-contract.md: ticked in the doc, routed, referenced by tests.

"Tested" is a heuristic (a test file mentions the URL pattern); it proves a test targets the endpoint,
not that the test is sufficient. Run: python manage.py contract_checklist
"""
import re
import uuid
from pathlib import Path

from django.conf import settings
from django.core.management.base import BaseCommand
from django.urls import Resolver404, resolve

ENDPOINT = re.compile(r"^- \[(?P<done>[ x])\] (?P<rest>.+)$")
ROUTE = re.compile(r"`(?P<method>GET|POST|PATCH|PUT|DELETE)\s+(?P<path>/api/v1/[^`\s]*)`")


class Command(BaseCommand):
    help = "Check every endpoint in docs/api-contract.md is ticked, routed and referenced by a test."

    def handle(self, *args, **opts):
        doc = Path(settings.BASE_DIR).parent / "docs" / "api-contract.md"
        tests = "\n".join(p.read_text() for p in Path(settings.BASE_DIR).glob("*/test*.py"))
        total = bad = 0
        for line in doc.read_text().splitlines():
            m = ENDPOINT.match(line)
            if not m:
                continue
            for r in ROUTE.finditer(m["rest"]):
                total += 1
                routed = self.routed(r["method"], r["path"])
                tested = self.tested(r["path"], tests)
                ticked = m["done"] == "x"
                ok = routed and tested and ticked
                bad += not ok
                flag = lambda b: "yes" if b else "NO "
                self.stdout.write(f"[{'OK ' if ok else 'GAP'}] {r['method']:<5} {r['path']:<58} "
                                  f"ticked={flag(ticked)} routed={flag(routed)} tested={flag(tested)}")
        self.stdout.write(f"\n{total - bad}/{total} endpoints fully covered ({bad} gaps).")

    @staticmethod
    def routed(method, path):
        concrete = re.sub(r"\{[^}]+\}", str(uuid.uuid4()), path)
        try:
            view = resolve(concrete).func
        except Resolver404:
            return False
        cls = getattr(view, "view_class", None)
        return bool(cls and hasattr(cls, method.lower()) or getattr(view, "actions", None))

    @staticmethod
    def tested(path, tests):
        pattern = re.escape(path).replace(r"\{", "{").replace(r"\}", "}")
        pattern = re.sub(r"\{[^}]+\}", r"(?:\\{[^}]*\\}|[^/\"'\\s{}]+)", pattern)
        if re.search(pattern.rstrip("/") + r"/?", tests):
            return True
        # URLs built in two pieces (f"{self.url}/assign/"): accept the action literal beside its resource prefix.
        prefix = re.match(r"(/api/v1/[a-z-]+/)", path)
        action = re.search(r"\}/([a-z-]+)/$", path)
        return bool(prefix and action and prefix[1] in tests and f"/{action[1]}/" in tests)
