# Libro.fm Audiobook Downloader

Small tool for checking your [libro.fm](https://libro.fm) library and downloading new books.

The tool is set to recheck the library every day and download new books. Books will be skipped if the folder already exists.

## Features

### Format
- Select from `MP3`, `M4B_MP3_FALLBACK` or `M4B_CONVERT_FALLBACK` formats. 
- `M4B_MP3_FALLBACK` is the default, but can run into issues where libro.fm does not have a m4b packaged for the book. In that case we'll download MP3s.
- `M4B_CONVERT_FALLBACK` will download M4Bs and in the event of failure will download  MP3s and use ffmpeg to create an `M4B` file
- `MP3` will download and unzip MP3s.


#### `MP3` / `M4B_MP3_FALLBACK` - Extra - Rename Chapters / Write Title Tag

Enable `RENAME_CHAPTERS` to rename files from `Track - #.mp3` to `### <Book Title> - <Chapter Title>` as provided by libro.fm
Additionally, if you enable `WRITE_TITLE_TAG`, each track's ID3 `title` field will be set to `### <Chapter Title>` as provided by libro.fm.

----

### API Server
After the initial download of your library, the container will run a API server.
Bind a host port to `8080` to access the services.

Endpoints:
- `GET`: `/` opens the web page described below
- `GET`: `/update` allows you to manually force a refresh (ie: when you just purchased a book). Pass `?overwrite=true` to force download your library.
- `GET`: `/history` returns a json with your download history
- `GET`: `/history/{isbn}` returns the single entry for an isbn
- `DELETE`: `/history/{isbn}` deletes the history entry for an isbn


----

### Manual approval and the web page

By default the container downloads every book it does not have yet on each scheduled check.
Set `MANUAL_APPROVAL=true` to stop that: the scheduled check still refreshes your Libro.fm library
and still looks for books that are already on your NAS, but nothing is downloaded until you ask for
it on the web page. `GET /update?overwrite=true` still downloads everything, so you can use it as an
escape hatch.

The page at port `8080` lists your library with one of these states:

- `New` - in your Libro.fm library, not on the NAS, not ignored
- `Found on NAS` - a folder on the NAS looks like this book. The page shows the folder it found and
  how sure it is. Choose `Confirm` to record the book as already on disk, so it is never downloaded,
  or `Not this book` to dismiss the suggestion.
- `On NAS` - either downloaded by this tool or confirmed by hand
- `Ignored` - never downloaded, and hidden from the `New` list

Books you queue show up as `Queued` and then `Downloading`. A failed download shows the error and a
`Retry` button. Books are written to a hidden `.partial` folder next to the final folder and only
moved into place once the download has finished, so Audiobookshelf never sees a half-written book.

The page talks to these endpoints:

- `GET /api/library` - the whole library with each book's state
- `POST /api/refresh` - start a library check in the background
- `POST /api/download` - `{"isbns": [...]}`, queues the books and returns `{"queued": n}`
- `POST /api/ignore` - `{"isbns": [...]}`
- `POST /api/unignore` - `{"isbns": [...]}`
- `POST /api/dismiss-match` - `{"isbns": [...]}`, hides a suggested NAS match
- `POST /api/mark-existing` - `{"items": [{"isbn": "...", "relativePath": "..."}]}`, records books
  that are already on disk
- `POST /api/forget` - `{"isbns": [...]}`, drops the download history entry so the book is new again


----

### Path Patterns
The application supports the following path tokens:
```
FIRST_AUTHOR - The first author in the list of authors
ALL_AUTHORS - All authors in the list of authors separated by ','
SERIES_NAME - The series name, if it exists
SERIES_NUM - The books respective series number, if it exists
SERIES_NUM_PADDED - The books respective series number zero padded to 2 digits, if it exists
BOOK_TITLE - The book title
ISBN - The ISBN of the book
FIRST_NARRATOR - The first narrator in the list of narrators
ALL_NARRATORS - All narrators in the list of narrators separated by ','
PUBLICATION_YEAR - Year book was published
PUBLICATION_MONTH - Month book was published (numerical)
PUBLICATION_DAY - Day book was published (numerical)
```

You can set the env var `PATH_PATTERN` to change the default path pattern. The default is:
`PATH_PATTERN=FIRST_AUTHOR/BOOK_TITLE`

Audiobookshelf only reads a series number in a book folder name when it is followed by ` - ` or `. `, so the recommended pattern for an Audiobookshelf library is
`PATH_PATTERN=FIRST_AUTHOR/SERIES_NAME/SERIES_NUM_PADDED. BOOK_TITLE` (giving `04. Title`). Separators next to an empty token are dropped, so a book without a series number still lands in `Author/Series/Title`.
`BOOK_TITLE` leaves out trailing notes in parentheses, such as `(Unabridged)` or `(Julia on the Go! Book 2)`.
Credentials such as `, PhD` or `, PsyD` are removed from author folder names, because Audiobookshelf treats a comma in an author folder as an author separator.
Single-file M4B downloads are named `<Title>.m4b` after the book, since the file name Libro.fm sends is sometimes truncated.

### Tracker Syncing

#### Hardcover

`HARDCOVER_SYNC_MODE` controls the sync mode to your hardcover book tracker:
```declarative
  LIBRO_WISHLISTS_TO_HARDCOVER // Sync Libro wishlists to Hardcover
  LIBRO_OWNED_TO_HARDCOVER // DEFAULT Sync Libro owned books to Hardcover
  LIBRO_ALL_TO_HARDCOVER // Sync both Libro wishlist and owned books to Hardcover
  HARDCOVER_WANT_TO_READ_TO_LIBRO // Sync Hardcover want-to-read books to Libro
  ALL // CAREFUL as this can cause double syncs. The service will remember what was synced, but you'll need to manaully clean up anything on hardcover or librofm
```

### Docker Compose Example
```
services:
  librofm-downloader:
    image: ghcr.io/burntcookie90/librofm-downloader:latest
    volumes:
      - /mnt/runtime/appdata/librofm-downloader:/data
      - /mnt/user/media/audiobooks:/media
    ports:
      # optional if you want to use the /update webhook or webui
      - 8080:8080 
    environment:
      - LIBRO_FM_USERNAME=<>
      - LIBRO_FM_PASSWORD=<>
      # extra optional: setting these enables them, dont add them if you dont want them.
      - MANUAL_APPROVAL=true #only download books you pick on the web page
      - FORMAT="M4B_MP3_FALLBACK/MP3/M4B_CONVERT_FALLBACK" #choose one `M4B_MP3_FALLBACK` is default
      - PARALLEL_COUNT="2" #increase parallel processing limit, default is 1, careful with memory usage!
      - LOG_LEVEL="NONE/INFO/VERBOSE"
      - SYNC_INTERVAL="h/d/w" #choose one
      # MP3 / M4B_MP3_FALLBACK only
      - RENAME_CHAPTERS=true #renames downloaded files with the chapter name provided by libro.fm
      - WRITE_TITLE_TAG=true #this one requires RENAME_CHAPTERS to be true as well
      - HARDCOVER_TOKEN=<>
      - SKIP_TRACKING_ISBNS=<>
      - HEALTHCHECK_ID=<>
```

To be notified when sync is failing visit https://healthchecks.io, create a check, and specify
the ID to the container using the `HEALTHCHECK_ID` environment variable.
