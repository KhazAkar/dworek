FROM golang:1.24-alpine AS build
WORKDIR /src
COPY go.mod ./
COPY cmd ./cmd
RUN CGO_ENABLED=0 go build -o /out/dworek-server ./cmd/dworek-server

FROM gcr.io/distroless/static-debian12
COPY --from=build /out/dworek-server /dworek-server
EXPOSE 8080
ENTRYPOINT ["/dworek-server"]
