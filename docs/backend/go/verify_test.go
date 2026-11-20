package verify

import (
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"sort"
	"testing"
	"time"
)

type vector struct {
	Name    string `json:"name"`
	Token   string `json:"token"`
	Proof   string `json:"proof"`
	JWKS    string `json:"jwks"`
	Expect  string `json:"expect"`
	Request *struct {
		Method string `json:"method"`
		URL    string `json:"url"`
	} `json:"request"`
	Verify struct {
		AppKeys   []string `json:"appKeys"`
		Now       int64    `json:"now"`
		Nonce     string   `json:"nonce"`
		Action    string   `json:"action"`
		AllowTest bool     `json:"allowTest"`
	} `json:"verify"`
}

type memJTI map[string]bool

func (m memJTI) SeenOrAdd(j string) bool {
	seen := m[j]
	m[j] = true
	return seen
}

func vectorDir() string {
	if d := os.Getenv("GEOIPHUB_VECTORS"); d != "" {
		return d
	}
	return filepath.Join("..", "..", "..", "protocol", "token", "vectors")
}

func load(t *testing.T, path string, v any) {
	t.Helper()
	b, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	if err := json.Unmarshal(b, v); err != nil {
		t.Fatal(err)
	}
}

func loadVector(t *testing.T, file string) (vector, *JWKS) {
	var v vector
	load(t, file, &v)
	var jwks JWKS
	load(t, filepath.Join(filepath.Dir(file), v.JWKS), &jwks)
	return v, &jwks
}

func outcome(err error) string {
	if err == nil {
		return "valid"
	}
	var e Error
	if errors.As(err, &e) {
		return string(e)
	}
	return err.Error()
}

func run(v vector, jwks *JWKS, seen JTICache) error {
	now := time.Unix(v.Verify.Now, 0)
	if v.Proof != "" {
		_, err := VerifyInline(v.Token, v.Proof, InlineOptions{JWKS: jwks, AppKeys: v.Verify.AppKeys, Method: v.Request.Method, URL: v.Request.URL, Now: now, AllowTest: v.Verify.AllowTest, SeenJTI: seen})
		return err
	}
	_, err := VerifyVerdict(v.Token, VerdictOptions{JWKS: jwks, AppKeys: v.Verify.AppKeys, Action: v.Verify.Action, Nonce: v.Verify.Nonce, Now: now, AllowTest: v.Verify.AllowTest})
	return err
}

func TestVectors(t *testing.T) {
	files, _ := filepath.Glob(filepath.Join(vectorDir(), "*.json"))
	sort.Strings(files)
	if len(files) == 0 {
		t.Fatal("no vectors in " + vectorDir())
	}
	for _, f := range files {
		v, jwks := loadVector(t, f)
		t.Run(v.Name, func(t *testing.T) {
			if got := outcome(run(v, jwks, memJTI{})); got != v.Expect {
				t.Fatalf("got %s, want %s", got, v.Expect)
			}
		})
	}
}

func TestProofReplay(t *testing.T) {
	v, jwks := loadVector(t, filepath.Join(vectorDir(), "inline-valid.json"))
	seen := memJTI{}
	if err := run(v, jwks, seen); err != nil {
		t.Fatal(err)
	}
	if got := outcome(run(v, jwks, seen)); got != "proof_replay" {
		t.Fatalf("got %s", got)
	}
}

func TestJWKSCache(t *testing.T) {
	v, jwks := loadVector(t, filepath.Join(vectorDir(), "verdict-unknown-kid.json"))
	clock := time.Unix(1000, 0)
	fetches := 0
	c := &JWKSCache{Fetch: func(string) (*JWKS, error) { fetches++; return jwks, nil }, Clock: func() time.Time { return clock }}
	c.ForToken(v.Token)
	clock = clock.Add(time.Minute)
	c.ForToken(v.Token)
	if fetches != 1 {
		t.Fatalf("fetches %d", fetches)
	}
	clock = clock.Add(5 * time.Minute)
	c.ForToken(v.Token)
	if fetches != 2 {
		t.Fatalf("fetches %d", fetches)
	}
}
