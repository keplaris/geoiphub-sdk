package verify

import (
	"bytes"
	"crypto/ecdh"
	"crypto/ecdsa"
	"crypto/ed25519"
	"crypto/elliptic"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"math/big"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"
)

const (
	Issuer        = "https://s.geoiphub.com"
	JWKSURL       = "https://s.geoiphub.com/.well-known/jwks.json"
	leewayS       = 30
	proofMaxAgeS  = 60
	typVerdict    = "gh-verdict+jwt"
	typInline     = "gh-inline+jwt"
	maxTokenBytes = 4096
)

var maxLifetimeS = map[string]int64{typVerdict: 120, typInline: 300}

type Error string

func (e Error) Error() string { return string(e) }

type JWK struct {
	Kty string `json:"kty"`
	Crv string `json:"crv"`
	X   string `json:"x"`
	Y   string `json:"y,omitempty"`
	Kid string `json:"kid,omitempty"`
}

type JWKS struct {
	Keys []JWK `json:"keys"`
}

type Claims map[string]any

type Result struct {
	Claims Claims
	Kid    string
	Allow  bool
}

type VerdictOptions struct {
	JWKS      *JWKS
	AppKeys   []string
	Action    string
	Nonce     string
	Now       time.Time
	AllowTest bool
}

type JTICache interface {
	SeenOrAdd(jti string) bool
}

type InlineOptions struct {
	JWKS      *JWKS
	AppKeys   []string
	Method    string
	URL       string
	Now       time.Time
	AllowTest bool
	SeenJTI   JTICache
}

type decoded struct {
	header map[string]any
	claims Claims
	input  []byte
	sig    []byte
}

func b64(s string) ([]byte, error) {
	if strings.ContainsAny(s, "\r\n") {
		return nil, Error("b64")
	}
	return base64.RawURLEncoding.DecodeString(s)
}

func sha256b64(s string) string {
	h := sha256.Sum256([]byte(s))
	return base64.RawURLEncoding.EncodeToString(h[:])
}

func jsonObject(b []byte) (map[string]any, error) {
	d := json.NewDecoder(bytes.NewReader(b))
	d.UseNumber()
	var m map[string]any
	if err := d.Decode(&m); err != nil || m == nil || d.More() {
		return nil, Error("json")
	}
	return m, nil
}

func decode(token string) (*decoded, bool) {
	if len(token) > maxTokenBytes {
		return nil, false
	}
	parts := strings.Split(token, ".")
	if len(parts) != 3 || parts[0] == "" || parts[1] == "" {
		return nil, false
	}
	hb, err1 := b64(parts[0])
	cb, err2 := b64(parts[1])
	sig, err3 := b64(parts[2])
	if err1 != nil || err2 != nil || err3 != nil {
		return nil, false
	}
	h, err1 := jsonObject(hb)
	c, err2 := jsonObject(cb)
	if err1 != nil || err2 != nil {
		return nil, false
	}
	return &decoded{h, c, []byte(parts[0] + "." + parts[1]), sig}, true
}

func str(m map[string]any, k string) (string, bool) {
	s, ok := m[k].(string)
	return s, ok
}

func integer(m map[string]any, k string) (int64, bool) {
	n, ok := m[k].(json.Number)
	if !ok {
		return 0, false
	}
	i, err := n.Int64()
	return i, err == nil
}

func nowS(t time.Time) int64 {
	if t.IsZero() {
		t = time.Now()
	}
	return t.Unix()
}

func verifySigned(token, typ string, jwks *JWKS, appKeys []string, now int64, allowTest bool) (*Result, error) {
	d, ok := decode(token)
	if !ok {
		return nil, Error("malformed")
	}
	if alg, _ := str(d.header, "alg"); alg != "EdDSA" {
		return nil, Error("alg")
	}
	if t, _ := str(d.header, "typ"); t != typ {
		return nil, Error("typ")
	}
	kid, _ := str(d.header, "kid")
	var key *JWK
	if jwks != nil {
		for i := range jwks.Keys {
			k := &jwks.Keys[i]
			if k.Kid == kid && k.Kty == "OKP" && k.Crv == "Ed25519" {
				key = k
				break
			}
		}
	}
	if key == nil {
		return nil, Error("kid_unknown")
	}
	pub, err := b64(key.X)
	if err != nil || len(pub) != ed25519.PublicKeySize || len(d.sig) != ed25519.SignatureSize || !ed25519.Verify(pub, d.input, d.sig) {
		return nil, Error("signature")
	}
	c := d.claims
	if iss, _ := str(c, "iss"); iss != Issuer {
		return nil, Error("iss")
	}
	aud, _ := str(c, "aud")
	if !contains(appKeys, aud) {
		return nil, Error("aud")
	}
	iat, ok1 := integer(c, "iat")
	exp, ok2 := integer(c, "exp")
	if !ok1 || !ok2 {
		return nil, Error("claims")
	}
	if exp <= iat || exp-iat > maxLifetimeS[typ] {
		return nil, Error("lifetime")
	}
	if now > exp+leewayS {
		return nil, Error("expired")
	}
	if now < iat-leewayS {
		return nil, Error("not_yet_valid")
	}
	env, _ := str(c, "env")
	if env != "live" && !(allowTest && env == "test") {
		return nil, Error("test_env")
	}
	a, _ := str(c, "a")
	return &Result{Claims: c, Kid: kid, Allow: a == "allow"}, nil
}

func contains(list []string, s string) bool {
	for _, v := range list {
		if s != "" && v == s {
			return true
		}
	}
	return false
}

func VerifyVerdict(token string, o VerdictOptions) (*Result, error) {
	r, err := verifySigned(token, typVerdict, o.JWKS, o.AppKeys, nowS(o.Now), o.AllowTest)
	if err != nil {
		return nil, err
	}
	if n, _ := str(r.Claims, "nonce"); o.Nonce != "" && n != o.Nonce {
		return nil, Error("nonce")
	}
	if act, ok := str(r.Claims, "act"); !ok || act != o.Action {
		return nil, Error("action")
	}
	return r, nil
}

func JWKThumbprint(j JWK) string {
	return sha256b64(fmt.Sprintf(`{"crv":"%s","kty":"%s","x":"%s","y":"%s"}`, j.Crv, j.Kty, j.X, j.Y))
}

func NormaliseHTU(raw string) (string, error) {
	u, err := url.Parse(raw)
	if err != nil || u.Scheme == "" || u.Host == "" {
		return "", Error("url")
	}
	scheme := strings.ToLower(u.Scheme)
	host := strings.ToLower(u.Host)
	if (scheme == "https" && strings.HasSuffix(host, ":443")) || (scheme == "http" && strings.HasSuffix(host, ":80")) {
		host = host[:strings.LastIndex(host, ":")]
	}
	path := u.EscapedPath()
	if path == "" {
		path = "/"
	}
	return scheme + "://" + host + path, nil
}

func proofKey(h map[string]any) (*JWK, *ecdsa.PublicKey, bool) {
	m, ok := h["jwk"].(map[string]any)
	if !ok {
		return nil, nil, false
	}
	j := &JWK{}
	j.Kty, _ = str(m, "kty")
	j.Crv, _ = str(m, "crv")
	j.X, _ = str(m, "x")
	j.Y, _ = str(m, "y")
	x, err1 := b64(j.X)
	y, err2 := b64(j.Y)
	if j.Kty != "EC" || j.Crv != "P-256" || err1 != nil || err2 != nil || len(x) != 32 || len(y) != 32 {
		return nil, nil, false
	}
	if _, err := ecdh.P256().NewPublicKey(append(append([]byte{4}, x...), y...)); err != nil {
		return nil, nil, false
	}
	return j, &ecdsa.PublicKey{Curve: elliptic.P256(), X: new(big.Int).SetBytes(x), Y: new(big.Int).SetBytes(y)}, true
}

func VerifyInline(token, proof string, o InlineOptions) (*Result, error) {
	now := nowS(o.Now)
	r, err := verifySigned(token, typInline, o.JWKS, o.AppKeys, now, o.AllowTest)
	if err != nil {
		return nil, err
	}
	p, ok := decode(proof)
	if !ok {
		return nil, Error("proof_malformed")
	}
	typ, _ := str(p.header, "typ")
	alg, _ := str(p.header, "alg")
	if typ != "gh-proof+jwt" || alg != "ES256" {
		return nil, Error("proof_header")
	}
	jwk, pub, ok := proofKey(p.header)
	if !ok {
		return nil, Error("proof_header")
	}
	cnf, _ := r.Claims["cnf"].(map[string]any)
	jkt, ok := str(cnf, "jkt")
	if !ok || JWKThumbprint(*jwk) != jkt {
		return nil, Error("proof_key")
	}
	digest := sha256.Sum256(p.input)
	if len(p.sig) != 64 || !ecdsa.Verify(pub, digest[:], new(big.Int).SetBytes(p.sig[:32]), new(big.Int).SetBytes(p.sig[32:])) {
		return nil, Error("proof_signature")
	}
	c := p.claims
	if ath, _ := str(c, "ath"); ath != sha256b64(token) {
		return nil, Error("proof_ath")
	}
	if htm, _ := str(c, "htm"); htm != strings.ToUpper(o.Method) {
		return nil, Error("proof_htm")
	}
	want, err := NormaliseHTU(o.URL)
	if htu, _ := str(c, "htu"); err != nil || htu != want {
		return nil, Error("proof_htu")
	}
	iat, ok := integer(c, "iat")
	if !ok || now-iat > proofMaxAgeS || iat-now > proofMaxAgeS {
		return nil, Error("proof_age")
	}
	if o.SeenJTI != nil {
		jti, _ := str(c, "jti")
		if jti == "" {
			return nil, Error("proof_malformed")
		}
		if o.SeenJTI.SeenOrAdd(jti) {
			return nil, Error("proof_replay")
		}
	}
	return r, nil
}

type JWKSCache struct {
	URL       string
	Fetch     func(url string) (*JWKS, error)
	Clock     func() time.Time
	mu        sync.Mutex
	jwks      *JWKS
	fetchedAt time.Time
}

func fetchJWKS(u string) (*JWKS, error) {
	c := http.Client{Timeout: 5 * time.Second}
	res, err := c.Get(u)
	if err != nil {
		return nil, err
	}
	defer res.Body.Close()
	if res.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("jwks: %s", res.Status)
	}
	var j JWKS
	return &j, json.NewDecoder(res.Body).Decode(&j)
}

func (c *JWKSCache) ForToken(token string) (*JWKS, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	clock, fetch, u := c.Clock, c.Fetch, c.URL
	if clock == nil {
		clock = time.Now
	}
	if fetch == nil {
		fetch = fetchJWKS
	}
	if u == "" {
		u = JWKSURL
	}
	age := clock().Sub(c.fetchedAt)
	known := false
	if d, ok := decode(token); ok && c.jwks != nil {
		kid, _ := str(d.header, "kid")
		for _, k := range c.jwks.Keys {
			known = known || k.Kid == kid
		}
	}
	if c.jwks == nil || age > time.Hour || (!known && age >= 5*time.Minute) {
		j, err := fetch(u)
		if err != nil {
			return c.jwks, err
		}
		c.jwks, c.fetchedAt = j, clock()
	}
	return c.jwks, nil
}
