#!/usr/bin/env python3
"""Fail when a commit message holds a reference the release notes would link as an issue that is not one.

semantic-release writes CHANGELOG.md through conventional-commits-parser 7.1.6 with the
conventionalcommits 10.4.3 preset's options, and every reference that parser extracts becomes a
`closes <link>` line in the notes. It does not read markdown, so a hex colour, a commit hash, a
`Class#member` or an `owner/repo#n` from another forge is linked to an issue of this repository that does
not exist, fenced code blocks included. This ports the parser's extraction (`regex.js`,
`CommitParser.js` and `utils.js` of that version) line by line. The preset's writer scans the subject
with its own regex from @conventional-changelog/template 1.4.2: markdown links, fenced code blocks,
code spans and URLs are protected segments, then `(?:owner/repository)?#[a-z0-9]+` — case-sensitive,
so `#ABC1` links nothing — and then a user mention; only an issue match yields a token, and the token
is the whole match text. A reference the subject already linked is then dropped: the template's
`includesReference` treats a reference without an owner as one of the context repository
Griefed/ServerPackCreator, so a subject linking `#438` also drops a body `GH#438`. The reported tokens
are the subject's tokens, then the surviving references, minus every plain `#<digits>`, which is a
genuine issue of this repository.

What keeps a token out of the notes is what the parser cannot match. A reference starts at a position
that no word character, `-`, `.` or `/` directly precedes, its issue must contain a digit, and it ends at
whitespace, the line end or one of `,;.)]` — anything else continues the run and the whole token is no
reference, so `#54a896.` is extracted and `` `#54a896` `` is not. The repository before the prefix is the
run of those same characters, not a whole word: `tough-cookie#1` has the repository `tough-cookie`, and
`714/#715` is read as owner `714` with an empty repository. An action keyword (`close`, `fix`, `resolve` and their forms; in a footer also the
`Closes:` spelling) splits the line into sentences, and a footer line whose token matches the trailer
convention (`Key: ` or `Key: #`, at column zero) is scanned with that spelling. A sentence carrying an
`http(s)://` URL yields no reference, and the scan then jumps past it. References are kept in parse
order and deduplicated case-insensitively per action and path, and those of git's metadata lines — the
`---` field markers of the parser's own `fieldPattern` — are not extracted at all.

Usage: python3 misc/commit-body-reference-check.py [--git-dir DIR] [REVISION ...]
       python3 misc/commit-body-reference-check.py [--git-dir DIR] --push BEFORE SHA BRANCH
       REVISION defaults to origin/main..HEAD and is passed to `git log` as is. --push derives the
       range from a push event: BEFORE..SHA, or, for a new branch (all-zero BEFORE) or a BEFORE the
       repository does not have (a force push), the commits of SHA that no other branch holds. An empty
       BEFORE means the run is not a push, and the check is skipped. A shallow repository is refused,
       because its history ends early and every commit before the boundary would look new.
"""

import re
import subprocess
import sys

REPO_CHARS = r"\w\-\./"
ACTIONS = r"close|closes|closed|fix|fixes|fixed|resolve|resolves|resolved"
# `getReferencesRegex`: the keyword is whole-word, and a sentence runs to the next keyword; `$` without
# the `m` flag is the end of the input, which is `\Z` here. In a footer the keyword may be followed by a
# colon — group numbering keeps `action` at 1 and the sentence at 2 in both spellings.
KEYWORD = rf"(?<!\w)(?:{ACTIONS})(?!\w)"
BODY_SENTENCES = re.compile(rf"(?<!\w)({ACTIONS})(?:\s+(.*?))(?={KEYWORD}|\Z)", re.I | re.A)
FOOTER_SENTENCES = re.compile(rf"(?<!\w)({ACTIONS}):?(?:\s+(.*?))(?={KEYWORD}|\Z)", re.I | re.A)
# `getReferencePartsRegex` with issuePrefixes ['#'], sticky: the scan of a line continues where the last
# reference ended and `.*?` covers the text up to it. The repository must be followed by a character the
# class does not hold — a prefix or a URL always is — and the issue lookahead demands a digit somewhere.
REFERENCE_PARTS = re.compile(rf".*?(?<![{REPO_CHARS}])(?:([{REPO_CHARS}]+)(?![{REPO_CHARS}]))?#"
                             rf"((?=[\w-]*\d)[\w-]+)(?=\s|\Z|[,;.)\]])", re.I | re.A)
URL = re.compile(r"\b(?:https?)://(?:www\.)?([-a-zA-Z0-9@:%_+.~#?&//=])+\b", re.I | re.A)
NOTES = re.compile(r"^(?:\*\s+)?(BREAKING CHANGE|BREAKING-CHANGE):\s*(.*)", re.I | re.A)
# `getFooterTokenRegex`: git trailer convention, the token at the beginning of the line.
FOOTER_TOKEN = re.compile(r"^(?:BREAKING CHANGE|[\w-]+)(?::\s+|\s+#).+", re.I | re.A)
# `defaultOptions.fieldPattern`: a git metadata marker is a line beginning and ending in `-`.
FIELD = re.compile(r"^-(?=.*\w)(.*?)-$", re.A)
HEADER = re.compile(r"^([^\s:()!]*)(?:\((.*)\))?!?: (.*)$", re.A)
GPG = re.compile(r"^\s*gpg:")
GENUINE = re.compile(r"#\d+")
# `referencesRegex` of @conventional-changelog/template 1.4.2 with the preset's issuePrefixes ['#'] and
# the default issuePattern: the protected segments first, then the issue, then a user mention. Flags are
# `gm`, so matching is case-sensitive — `#ABC1` is no issue in a subject — and `^`/`$` are line anchors.
PROTECTED_SEGMENTS = (
    r"\[(?:[^[\]]|\[[^[\]]*])*]\((?:[^()\n]|\([^()\n]*\))*\)",                             # [text](url)
    r"\[(?:[^[\]]|\[[^[\]]*])*]\[[^[\]]*]",                                               # [text][ref]
    r"^[ \t]*(?=(?P<fence>`{3,}|~{3,}))(?P=fence)(?:(?<=`)[^`\n]*|(?<=~)[^\n]*)$"        # ```code block```
    r"[\s\S]*?(?:^[ \t]*(?P=fence)[ \t]*\r?$|(?![\s\S]))",
    r"(?<!`)(?=(?P<code>`{1,16}(?!`)))(?P=code)[^\n]*?(?<!`)(?P=code)(?!`)",              # `code span`
    r"https?:\/\/(?:[^\s()]|\([^\s()]*\))+",                                              # https://url
)
USER_MENTION = r"\B@(?P<user>[a-z0-9](?:-?[a-z0-9/]){0,38})"
SUBJECT_REFERENCES = re.compile(
    "|".join((*PROTECTED_SEGMENTS,
              rf"(?:(?<![\w./-])(?P<owner>[\w.-]+)/(?P<repository>[\w./-]+))?"
              rf"(?P<prefix>#)(?P<issue>[a-z0-9]+)",
              USER_MENTION)), re.M | re.A)
# The repository the notes are written for; `includesReference` reads a reference without an owner as a
# reference of it.
CONTEXT_REPOSITORY = "griefed/serverpackcreator"
EMPTY_OBJECT_ID = "0" * 16


def _trim_new_lines(text: str) -> str:
    """utils.js `trimNewLines`: strip the leading and trailing newlines, keep inner ones."""
    first = re.search(r"[^\r\n]", text)
    if not first:
        return ""
    end = len(text) - 1
    while text[end] in "\r\n":
        end -= 1
    return text[first.start():end + 1]


def _reference_parts(sentence: str, action, pos: int):
    """`CommitParser.parseReference`: the first reference of `sentence` from `pos`, or None.

    Returns the reference and the scan position to continue from — the JavaScript regexes are sticky,
    so a line is scanned once and `.*?` covers the text up to the next reference.
    """
    match = REFERENCE_PARTS.match(sentence, pos)
    if not match:
        return None
    repository = match.group(1)
    owner = None
    if repository:
        slash = repository.find("/")
        if slash != -1:
            owner, repository = repository[:slash], repository[slash + 1:]
    # `parseReference` puts the prefix back in front of the captured issue.
    return (action, owner, repository, f"#{match.group(2)}"), match.end()


def _split_sentences(line: str, regex) -> list:
    """`CommitParser.parseReferences`: (action, sentence) pairs covering the line in order.

    Text outside of action sentences — `#1` in `#1 Fixes #2` — is its own sentence, without an action.
    """
    sentences = []
    last = 0
    for match in regex.finditer(line):
        sentences.append((None, line[last:match.start()]))
        sentences.append((match.group(1), match.group(2) or ""))
        last = match.end()
    sentences.append((None, line[last:]))
    return sentences


def _parse_references(line: str, is_footer_token: bool) -> list:
    """The references one line contributes to `commit.references`, in parse order."""
    found = []
    for action, sentence in _split_sentences(line, FOOTER_SENTENCES if is_footer_token else BODY_SENTENCES):
        # `parseReference` declines the whole sentence for a URL, which ends its scan.
        if URL.search(sentence):
            continue
        pos = 0
        while True:
            parsed = _reference_parts(sentence, action, pos)
            if not parsed:
                break
            found.append(parsed[0])
            pos = parsed[1]
    return found


def _deduplicate(references: list) -> list:
    """`cleanupCommit`: first mention wins, key `action owner/repository#issue` lowercased."""
    seen = set()
    kept = []
    for action, owner, repository, issue in references:
        uid = f"{action or ''} {owner or ''}/{repository or ''}{issue}".lower()
        if uid not in seen:
            seen.add(uid)
            kept.append((owner, repository, issue))
    return kept


def _label(owner, repository, issue: str) -> str:
    """A reference as the preset's writer reads it: its parts rejoined into one token."""
    if owner and repository:
        return f"{owner}/{repository}{issue}"
    if owner:
        return f"{owner}/{issue}"
    if repository:
        return f"{repository}{issue}"
    return issue


def _parse_meta(lines: list, index: int):
    """`CommitParser.parseMeta` at `lines[index]`: consume git's metadata lines.

    Returns the index of the next line and whether a field captured content; a marker whose field is
    empty consumes only itself, and content lines run until the next marker.
    """
    field = None
    parsed = False
    while index < len(lines):
        match = FIELD.match(lines[index])
        if match:
            field = match.group(1) or None
            index += 1
            continue
        if field:
            parsed = True
            index += 1
        else:
            break
    return index, parsed


def _parse_notes(lines: list, index: int, references: list):
    """`CommitParser.parseNotes` at `lines[index]`: consume a note, return its next line or None.

    A note ends at a metadata field that captured content, at the end of the message, or right after a
    continuation line that is itself a footer token; its other continuation lines are scanned.
    """
    match = NOTES.match(lines[index])
    if not match:
        return None
    index += 1
    while index < len(lines):
        index, consumed = _parse_meta(lines, index)
        if consumed or index >= len(lines):
            return index
        after_note = _parse_notes(lines, index, references)
        if after_note is not None:
            return after_note
        is_footer_token = bool(FOOTER_TOKEN.match(lines[index]))
        references.extend(_parse_references(lines[index], is_footer_token))
        index += 1
        if is_footer_token:
            break
    return index


def _extract_parts(message: str) -> list:
    """Every reference of a raw commit message as parser 7.1.6 reads it, as `(owner, repository, issue)`.

    The parts are what the preset's writer compares: `issue` carries the `#` prefix, and a missing
    `owner` means the writer reads the reference as one of the context repository.
    """
    lines = [line for line in _trim_new_lines(message).split("\n") if not GPG.match(line)]
    references = []
    if not lines:
        return []
    references.extend(_parse_references(lines[0], False))
    index = 1
    while index < len(lines):
        index, _ = _parse_meta(lines, index)
        if index >= len(lines):
            break
        after_note = _parse_notes(lines, index, references)
        if after_note is not None:
            index = after_note
            continue
        is_footer_token = bool(FOOTER_TOKEN.match(lines[index]))
        references.extend(_parse_references(lines[index], is_footer_token))
        index += 1
    return _deduplicate(references)


def extract(message: str) -> list:
    """The references parser 7.1.6 puts in `commit.references` for a raw commit message."""
    return [_label(owner, repository, issue) for owner, repository, issue in _extract_parts(message)]


def _subject_tokens(subject: str) -> list:
    """The tokens the writer's `formatReferences` links in a subject, in the order it meets them.

    The scan is the template's `referencesRegex`: a protected segment or a user mention yields nothing
    and consumes its text, and only an issue match yields a token — the whole match text, so a token
    carries its `owner/repository` and a run of letters is a token as much as a number is.
    """
    return [match.group(0) for match in SUBJECT_REFERENCES.finditer(subject)
            if match.group("issue")]


def _already_in_subject(tokens: list, owner, repository, issue: str) -> bool:
    """Template 1.4.2 `includesReference` for one extracted reference against the subject's tokens.

    A reference without an owner cannot name another repository and is read as one of the context
    repository, whatever repository it does carry; comparison is lower-case on both sides.
    """
    reference_repository = f"{owner}/{repository}".lower() if owner else CONTEXT_REPOSITORY
    label = issue.lower()
    return any(text == f"{reference_repository}{label}"
               or (reference_repository == CONTEXT_REPOSITORY and text == label)
               for text in (token.lower() for token in tokens))


def mislinked(message: str) -> list:
    """Every reference in `message` the release notes would link although it is not an issue number."""
    header = HEADER.match(_trim_new_lines(message).split("\n", 1)[0])
    tokens = _subject_tokens(header.group(3)) if header else []
    # The writer drops a reference the subject already links before it writes the notes.
    surviving = [_label(*parts) for parts in _extract_parts(message)
                 if not _already_in_subject(tokens, *parts)]
    return [token for token in tokens + surviving if not GENUINE.fullmatch(token)]


def push_revisions(before: str, sha: str, branch: str, has_commit) -> list:
    """The `git log` revisions a push added, or None when there is no push (`before` empty)."""
    if not before:
        return None
    if before.startswith(EMPTY_OBJECT_ID) or not has_commit(before):
        return [sha, "--not", f"--exclude={branch}", "--branches"]
    return [f"{before}..{sha}"]


def main() -> int:
    args = sys.argv[1:]
    git = ["git"]
    if args[:1] == ["--git-dir"]:
        git += ["--git-dir", args[1]]
        args = args[2:]

    def run(*command: str) -> subprocess.CompletedProcess:
        return subprocess.run([*git, *command], capture_output=True, text=True)

    if run("rev-parse", "--is-shallow-repository").stdout.strip() == "true":
        print("commit-body-reference-check: the repository is shallow, so its history ends early and every "
              "commit before the boundary would look new. Fetch the full history (a `--filter=tree:0` clone "
              "carries every commit and costs a few megabytes).")
        return 1
    if args[:1] == ["--push"]:
        before, sha, branch = args[1:4]
        revisions = push_revisions(before, sha, branch,
                                   lambda rev: run("cat-file", "-e", f"{rev}^{{commit}}").returncode == 0)
        if revisions is None:
            print("commit-body-reference-check: skipped, this run is not a push, so there is no pushed range")
            return 0
    else:
        revisions = args or ["origin/main..HEAD"]

    log = run("log", "-z", f"--format=%h%n%B", *revisions, "--")
    if log.returncode != 0:
        print(f"commit-body-reference-check: cannot resolve {' '.join(revisions)}\n    {log.stderr.strip()}")
        return 1
    records = [record for record in log.stdout.split("\0") if record.strip()]
    offenders = 0
    for record in records:
        short_hash, _, body = record.partition("\n")
        tokens = mislinked(body)
        if tokens:
            offenders += 1
            print(f"MISLINKED REFERENCE {short_hash} {body.splitlines()[0] if body else ''}\n"
                  f"    {' '.join(tokens)}")
    if offenders:
        print(f"\n{offenders} commit(s) would link a non-issue as an issue in the release notes. Put each "
              "token in backticks, with the closing tick directly after it, or link a real issue as a plain "
              "#<number> or a URL.")
        return 1
    print(f"commit-body-reference-check: clean ({len(records)} commits in {' '.join(revisions)})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
