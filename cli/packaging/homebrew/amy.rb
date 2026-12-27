# Reference Homebrew formula for `amy`, the Amethyst CLI.
#
# The formula is live in Homebrew/homebrew-core (`brew install amy`), whose BrewTestBot bumps it on
# every stable release. This copy is where a change to it starts, and works in a personal tap
# (`Formula/amy.rb`) as it is.
#
# The url + sha256 below are kept in sync automatically on every stable release
# by .github/workflows/bump-homebrew-formula.yml (it downloads the published
# `amy-<version>-jvm.tar.gz`, recomputes the sha256, and opens a PR). To refresh
# by hand instead:
#   curl -fsSL -o amy-jvm.tar.gz \
#     https://github.com/vitorpamplona/amethyst/releases/download/vX.Y.Z/amy-X.Y.Z-jvm.tar.gz
#   shasum -a 256 amy-jvm.tar.gz
#
# Why a pre-built jar bundle instead of building from source:
#   homebrew-core builds inside a network sandbox, so a Gradle build cannot
#   resolve its Maven dependencies there. The accepted pattern for JVM tools is
#   to download a pre-built, no-JRE jar bundle and depend on the system openjdk.
#   We publish exactly that as `amy-<version>-jvm.tar.gz` (bin/amy + lib/*.jar,
#   no bundled runtime) from .github/workflows/create-release.yml.
#
# Do NOT "simplify" this formula to match `desktopApp/packaging/homebrew/
# amethyst-nostr.rb`. That cask had its `livecheck` block and inline comments
# stripped on review, but homebrew-CASK and homebrew-CORE differ here: in a
# sample of 300 core formulae with GitHub-release URLs, 127 declare `livecheck`
# (62 with `:github_latest`), and 109 of 200 carry indented inline comments.
# The `livecheck` below is load-bearing — it is what lets BrewTestBot open the
# version-bump PRs.
class Amy < Formula
  desc "Nostr client from the Amethyst project"
  homepage "https://github.com/vitorpamplona/amethyst"
  url "https://github.com/vitorpamplona/amethyst/releases/download/v1.22.2/amy-1.22.2-jvm.tar.gz"
  sha256 "3790fd20cd36a6f9774eadd41921d0579689106cedfd6d438fec5c3530a576b7"
  license "MIT"

  # Lets homebrew-core's BrewTestBot auto-open version-bump PRs when a new
  # stable GitHub release appears.
  livecheck do
    url :stable
    strategy :github_latest
  end

  depends_on "openjdk"

  def install
    # Tarball top level is bin/ and lib/ (the Gradle installDist layout).
    libexec.install Dir["*"]
    # Wrapper on PATH that pins JAVA_HOME to Homebrew's openjdk so amy runs
    # regardless of the user's own Java setup.
    (bin/"amy").write_env_script libexec/"bin/amy", JAVA_HOME: formula_opt_prefix("openjdk")
  end

  test do
    assert_match "Amethyst command-line interface", shell_output("#{bin}/amy --help 2>&1")
  end
end
