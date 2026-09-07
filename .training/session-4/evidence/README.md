# Evidence

Real logs from the runs that produced the results in `../baseline-verification.md`. Each file
records the command, the working directory, the date, the tool versions and the outcome.

Test counts are parsed out of `build/test-results/test/TEST-*.xml`, not read off the
`BUILD SUCCESSFUL` line. A green build that ran no tests is not evidence.

Everything here was produced on the facilitator's machine. **A log handed to you is not your
own run.** Until you run the suite yourself, your own result is UNKNOWN.

The files carry a `.txt` extension rather than `.log` only because the repository's
`.gitignore` excludes `*.log`; the contents are plain captured output.
