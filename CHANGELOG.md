# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project uses [Calendar Versioning](https://calver.org/) in the form
`YYYY.M.PATCH`.

## [Unreleased]

### Changed

- Use the published A+ client and course configuration libraries.

### Fixed

- Prevent duplicate grade publication after ambiguous delivery or cancellation.
- Correct localized submission filenames and A+ file-field detection.
- Prevent HTTP client limits from unnecessarily throttling A+ requests.

## [2026.7.0]

### Added

- A single application version shared by the frontend and backend.
- The public source repository, licensed under the GNU Affero General Public
  License v3.0 or later.
- The public documentation site at https://jaakkonakaza.github.io/hanami/.
- The release process description in `RELEASING.md` and this changelog.
- A+ submission tags in grading queues, grading workspaces, and feedback file cards.
