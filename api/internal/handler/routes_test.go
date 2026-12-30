package handler

import "testing"

func TestRoutes_UnknownPathIsNotFound(t *testing.T) {
	got := newWorld(t).call("/api/nope", ownerTok, map[string]any{})
	if got.status != 404 || got.body["error"] != "not_found" {
		t.Fatalf("answer = %+v", got)
	}
}
