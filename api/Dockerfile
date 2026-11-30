FROM --platform=$BUILDPLATFORM golang:1.27-alpine AS builder
ARG TARGETOS
ARG TARGETARCH
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY . .
RUN CGO_ENABLED=0 GOOS=$TARGETOS GOARCH=$TARGETARCH go build -trimpath -ldflags="-s -w" -o /famiro-api ./cmd/server

FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=builder /famiro-api /famiro-api
USER nonroot:nonroot
EXPOSE 8080
ENTRYPOINT ["/famiro-api"]
