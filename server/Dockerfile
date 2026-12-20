FROM golang:1.26-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY cmd ./cmd
COPY internal ./internal
RUN CGO_ENABLED=0 go build -o /out/dworek-server ./cmd/dworek-server

FROM gcr.io/distroless/static-debian12
COPY --from=build /out/dworek-server /dworek-server
EXPOSE 8080
EXPOSE 8081
ENTRYPOINT ["/dworek-server"]
