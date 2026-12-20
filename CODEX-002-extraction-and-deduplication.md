# Codex 002 — Extract text and compare two Scrivener projects

Work in TheTomoeProject. Read CONCEPT.md, ARCHITECTURE.md, the README and the inventory code. CODEX-001 was reported complete at local commit `7f80bdc`. Inspect the current checkout, retain subsequent work and reuse its inventory model. Implement, test and commit this increment locally.

**Show Larry where notes repeat within and across two novels, and make a one-sentence addition easy to find.** Preserve every occurrence. All comparisons are read-only.

## Start with the source

If Larry provides a closed local copy explicitly for testing, run the existing inventory first. Check for missing binder branches, unexpected file roles and warnings that would affect extraction. Correct small mapping problems with invented regression cases. Record any unsupported layouts. Leave visual comparison with Scrivener marked pending unless actually performed. Without a copy, proceed using synthetic projects. Never search the laptop for manuscripts.

## Give the author one new command

Add a second invented example and document these invocations. Keep the existing inventory CLI and output compatible.

```sh
mvn clean verify
java -jar target/tomoe.jar compare "examples/Example.scriv" "examples/Companion.scriv"
java -jar target/tomoe.jar compare "examples/Example.scriv" "examples/Companion.scriv" --format json
```

Accept the same package and binder paths as inventory. Label inputs A and B. Reject accidental comparison of the same resolved project with itself. Preserve the existing read-only boundaries, diagnostic conventions and exit codes. If either input fails fatally, identify the failing side and avoid reporting a successful comparison.

## Extract the writing

- Reuse inventoried associations. Extract identified RTF and plain-text manuscript content, notes and synopses, including text attached to folders. Use a maintained parser or the JDK where adequate. Avoid regex-based RTF stripping. Document the supported formats and limitations.
- Keep the extracted text intact in memory. Retain input label, item identity, binder location, file role, package-relative path and paragraph positions. Include trash in coverage but exclude it from matching by default. A repeated native UUID in separate projects must never collapse two occurrences.
- Account for every inventoried file once per input. Distinguish extracted, empty, deliberately excluded, unsupported, ambiguous and failed files. Include counts by role. Known binary attachments are expected exclusions. A failed or uncertain text extraction must make incomplete coverage visible. Never interpret a failed conversion as an empty document or match two blanks.

## Compare the text

1. Group identical extracted documents. Separately identify matches after conservative normalization. Use Unicode NFC, consistent line endings and normalized horizontal whitespace. Preserve paragraph boundaries, punctuation, case and accents. Confirm equality after any hash lookup.
2. Index nonblank paragraphs by normalized content to find overlap among the remaining documents. Preserve occurrence order and multiplicity. Avoid comparing every document pair. Consolidate repeated runs or group occurrences so a common paragraph does not produce thousands of pairwise lines.
3. For documents sharing passages, show the common locations and the unmatched ranges on each side. Include a simple way to inspect a selected pair locally, such as `--diff A:3 B:7` using report IDs. An extra sentence in the middle of a paragraph must remain visible in the paired text diff even if that paragraph no longer matches. Allow manual comparison when no paragraph matches. Use neutral A/B labels since neither input is necessarily newer.

Report within-A, within-B and cross-project matches distinctly. A group spanning both projects may also repeat within one. Count each occurrence once in global totals. Grouping is a reading aid. Never infer which wording is authoritative or delete repeated dialogue.

## Make the results useful

Default output should give a short coverage summary, duplicate groups with navigable source references, and the most useful overlap candidates. Provide stable JSON for the full list. If the terminal view is shortened, show the omitted count. Keep prose out of ordinary reports and diagnostics. Show manuscript text only for an explicitly requested local diff. Titles and relative paths are private too.

Report the total extracted words eligible for comparison and words remaining if each normalized whole-document group were represented once. Use the same documented count on both sides. Keep paragraph overlap separate to avoid double-counting savings. Label this as a hypothetical reduction in repeated text. Token counts and actual model savings are outside this commission.

## Try it and commit

- Keep inventory tests passing. Cover Unicode and escaped RTF, paragraph breaks, notes on folders, identical text in different formats, whitespace-only changes, different punctuation, repeated dialogue, copied IDs, empty files, unsupported files and extraction failures.
- Demonstrate a repeated note within A and across B. Add a sentence inside a paragraph in a variant with another shared paragraph. Verify the common passage, the exact added sentence in the requested diff and the source locations. Check a one-paragraph revision by manual comparison too.
- Run both packaged commands, parse the JSON and verify stable ordering, reconciled counts, privacy of default output and unchanged source trees. Exercise the diff and incomplete-input paths.
- Update the README with a short example and interpretation. Keep all real manuscripts, reports, titles and paths outside Git and the completion message. Run `mvn clean verify`, inspect the staged changes and commit the intended files locally. No push.

Return the commit, test results, example comparison totals, commands for Larry and any real-project limitations. Stop here. Defer semantic matching, database storage, LLMs and lore extraction until we see what the comparison reveals.
