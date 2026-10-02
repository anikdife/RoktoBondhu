# Multi-stage build: a real Go toolchain to compile, then a tiny alpine
# image to actually run -- keeps the running container's memory/disk
# footprint in line with the "~30-80MB RAM" budget from the roadmap.

FROM golang:1.22-alpine AS builder
WORKDIR /src

COPY go.mod go.sum* ./
# go.sum may not exist yet in a freshly-scaffolded repo (it gets generated
# the first time `go mod tidy` runs with real internet access, which this
# build stage has even if your dev sandbox doesn't). `go mod tidy` here is
# a safety net, not a permanent substitute for committing go.sum.
RUN go mod tidy

COPY . .
RUN go mod tidy
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o /bin/api ./cmd/api
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o /bin/import-hospitals ./cmd/import-hospitals

FROM alpine:3.19
RUN apk add --no-cache ca-certificates
COPY --from=builder /bin/api /usr/local/bin/api
COPY --from=builder /bin/import-hospitals /usr/local/bin/import-hospitals

EXPOSE 8080
ENTRYPOINT ["/usr/local/bin/api"]
