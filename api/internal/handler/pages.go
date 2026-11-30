package handler

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
)

const hubLink = "intent://checkout#Intent;scheme=famirohub;end"

type copyText struct{ en, ja string }

var (
	done      = copyText{en: "Payment complete.", ja: "お支払いが完了しました。"}
	cancelled = copyText{en: "Payment cancelled.", ja: "お支払いはキャンセルされました。"}
	back      = copyText{en: "Return to Famiro Hub", ja: "Famiro Hub に戻る"}
)

const pageStyle = "body{margin:0;padding:48px 24px;font:17px/1.5 system-ui,sans-serif;text-align:center;background:#f5f6fa;color:#12151c}a{display:inline-block;margin-top:16px;padding:12px 28px;border-radius:24px;background:#17a673;color:#fff;text-decoration:none;font-weight:600}"

// page answers Stripe's return to the browser and sends it back to the hub app.
func page(text copyText) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		lang := language(r.Header.Get("Accept-Language"))
		link, _ := json.Marshal(hubLink)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprintf(w, `<!doctype html><html lang="%s"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Famiro</title><style>%s</style><p>%s</p><a href="%s">%s</a><script>location.href=%s</script></html>`,
			lang, pageStyle, pick(text, lang), hubLink, pick(back, lang), link)
	}
}

func language(header string) string {
	for _, part := range strings.Split(header, ",") {
		tag, _, _ := strings.Cut(part, ";")
		primary, _, _ := strings.Cut(strings.ToLower(strings.TrimSpace(tag)), "-")
		if primary == "ja" || primary == "en" {
			return primary
		}
	}
	return "en"
}

func pick(text copyText, lang string) string {
	if lang == "ja" {
		return text.ja
	}
	return text.en
}
