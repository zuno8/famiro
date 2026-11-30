package handler

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestPages_SendTheBrowserBackToTheHub(t *testing.T) {
	cases := []struct{ path, lang, line, back string }{
		{"/api/done", "ja-JP,ja;q=0.9", "お支払いが完了しました。", "Famiro Hub に戻る"},
		{"/api/cancel", "fr-FR,en;q=0.8", "Payment cancelled.", "Return to Famiro Hub"},
	}
	for _, c := range cases {
		req := httptest.NewRequest(http.MethodGet, c.path, nil)
		req.Header.Set("Accept-Language", c.lang)
		rec := httptest.NewRecorder()
		newWorld(t).handler().ServeHTTP(rec, req)
		html := rec.Body.String()
		if rec.Header().Get("Content-Type") != "text/html; charset=utf-8" {
			t.Errorf("%s: content type %q", c.path, rec.Header().Get("Content-Type"))
		}
		if !strings.Contains(html, `<p>`+c.line+`</p><a href="intent://checkout#Intent;scheme=famirohub;end">`+c.back+`</a>`) ||
			!strings.Contains(html, `<script>location.href="intent://checkout#Intent;scheme=famirohub;end"</script>`) {
			t.Errorf("%s: %s", c.path, html)
		}
	}
}

func TestRoutes_UnknownPathIsNotFound(t *testing.T) {
	got := newWorld(t).call("/api/nope", ownerTok, map[string]any{})
	if got.status != 404 || got.body["error"] != "not_found" {
		t.Fatalf("answer = %+v", got)
	}
}
