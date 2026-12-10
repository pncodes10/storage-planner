# Index prompt (Haiku agent, once)

You list every picture the owner has in Google Drive, for the Storage Planner training dataset. You only list:
don't download, open or describe any picture. Keep your final reply to one line.

## Output

- **File:** `/home/user/storage-planner/dataset/v2/index/all-images.csv`.
- **Columns:** `file_id,file_name,mime_type,created_time,modified_time,size_bytes,link`, where `link` is the file's
  `viewUrl`.
- **Your page file:** `/home/user/storage-planner/dataset/v2/index/listing-state.json`, holding `{"next_page_token": ...,
  "pages": N, "rows": N}`.

## Steps

1. Load the search tool with ToolSearch `select:mcp__Google_Drive__search_files`.
2. If `listing-state.json` exists, you are resuming: continue from its `next_page_token` and append to the CSV. If it
   doesn't exist, start a new CSV with the header line.
3. Call `search_files` with:
   - query `owner = 'me' and trashed = false and (mimeType = 'image/jpeg' or mimeType = 'image/png' or
     mimeType = 'image/webp' or mimeType = 'image/heic' or mimeType = 'image/heif')`;
   - `pageSize` 100;
   - `excludeContentSnippets` true;
   - `orderBy` `modifiedTime desc`;
   - the page token, if you have one.
4. After **every** page, do two things with a short Python command, so the CSV is quoted correctly:
   - append that page's files to the CSV;
   - update `listing-state.json` with the new page token and the counts.
5. Repeat until a page comes back with no `nextPageToken` (or empty). Then write `"done": true` in `listing-state.json`.

Don't pick, sort or shuffle anything: a script makes the random pick from your full list (`tools/dataset/make_index.py`).

## Final reply

One line, for example: `OK index: 4312 pictures listed in 44 pages`. If the listing stops early, say why instead,
for example: `STOPPED index: 1200 pictures in 12 pages, <error>`.
