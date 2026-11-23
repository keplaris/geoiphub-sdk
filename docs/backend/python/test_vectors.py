import json
import os
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

from geoiphub_verify import JwksCache, verify_inline, verify_verdict

HERE = pathlib.Path(__file__).resolve().parent
VECTORS = pathlib.Path(os.environ.get("GEOIPHUB_VECTORS", HERE / ".." / ".." / ".." / "protocol" / "token" / "vectors")).resolve()


def load(path):
    return json.loads(pathlib.Path(path).read_text())


def run(v):
    jwks = load(VECTORS / v["jwks"])
    o = v["verify"]
    common = dict(jwks=jwks, app_keys=o["appKeys"], now=o["now"], allow_test=o.get("allowTest", False))
    if "proof" in v:
        return verify_inline(v["token"], v["proof"], method=v["request"]["method"], url=v["request"]["url"],
                             seen_jti=set(), **common)
    return verify_verdict(v["token"], action=o.get("action"), nonce=o.get("nonce"), **common)


class Vectors(unittest.TestCase):
    def test_vectors(self):
        files = sorted(VECTORS.glob("*.json"))
        self.assertTrue(files)
        for f in files:
            v = load(f)
            with self.subTest(v["name"]):
                r = run(v)
                self.assertEqual("valid" if r["ok"] else r["error"], v["expect"])
                print(f"ok {v['name']} -> {v['expect']}")

    def test_proof_replay(self):
        v = load(VECTORS / "inline-valid.json")
        seen = set()
        args = dict(jwks=load(VECTORS / v["jwks"]), app_keys=v["verify"]["appKeys"], now=v["verify"]["now"],
                    method=v["request"]["method"], url=v["request"]["url"], seen_jti=seen)
        self.assertTrue(verify_inline(v["token"], v["proof"], **args)["ok"])
        self.assertEqual(verify_inline(v["token"], v["proof"], **args)["error"], "proof_replay")

    def test_jwks_cache(self):
        v = load(VECTORS / "verdict-unknown-kid.json")
        jwks = load(VECTORS / v["jwks"])
        state = {"clock": 1000, "fetches": 0}

        def fetch(_):
            state["fetches"] += 1
            return jwks

        cache = JwksCache(fetch_jwks=fetch, clock=lambda: state["clock"])
        cache.for_token(v["token"])
        state["clock"] += 60
        cache.for_token(v["token"])
        self.assertEqual(state["fetches"], 1)
        state["clock"] += 300
        cache.for_token(v["token"])
        self.assertEqual(state["fetches"], 2)


if __name__ == "__main__":
    unittest.main(verbosity=2)
