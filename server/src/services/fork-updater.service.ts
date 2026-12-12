import { BadRequestException, Injectable, InternalServerErrorException } from '@nestjs/common';
import { execFile } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { promisify } from 'node:util';

const execFileAsync = promisify(execFile);

const GITHUB_REPO = process.env.IMMICH_FORK_GITHUB_REPO || 'soporte732/immich';
const VERSION_FILE = '/opt/immich/app/.fork-version';
const UPDATER_SCRIPT = '/opt/immich/fork-updater.sh';
const UPDATER_SERVICE = '/etc/systemd/system/immich-fork-updater.service';
const TARGET_FILE = '/tmp/immich-fork-update-target.env';
const UPDATE_LOG_FILE = '/tmp/immich-fork-update.log';
const FALLBACK_VERSION = 'v3.4.1-custom.1';

interface GithubAsset {
  name: string;
  browser_download_url: string;
}

interface GithubRelease {
  tag_name: string;
  name?: string;
  body?: string;
  html_url: string;
  published_at?: string;
  draft?: boolean;
  prerelease?: boolean;
  assets?: GithubAsset[];
}

export interface ForkUpdateStatusDto {
  repo: string;
  currentVersion: string;
  latestVersion: string | null;
  updateAvailable: boolean;
  releaseName: string | null;
  releaseNotes: string | null;
  releaseUrl: string | null;
  publishedAt: string | null;
  downloadUrl: string | null;
  autoUpdateConfigured: boolean;
  lastLog: string | null;
  error?: string;
}

@Injectable()
export class ForkUpdaterService {
  private readCurrentVersion(): string {
    if (process.env.IMMICH_FORK_VERSION) {
      return process.env.IMMICH_FORK_VERSION.trim();
    }
    try {
      if (existsSync(VERSION_FILE)) {
        const val = readFileSync(VERSION_FILE, 'utf8').trim();
        if (val) return val;
      }
    } catch {
      // ignore
    }
    return FALLBACK_VERSION;
  }

  private readLastLog(): string | null {
    try {
      if (existsSync(UPDATE_LOG_FILE)) {
        const lines = readFileSync(UPDATE_LOG_FILE, 'utf8').trim().split('\n');
        return lines.slice(-40).join('\n');
      }
    } catch {
      // ignore
    }
    return null;
  }

  private isAutoUpdateConfigured(): boolean {
    return existsSync(UPDATER_SCRIPT) && existsSync(UPDATER_SERVICE);
  }

  private async fetchLatestBundleRelease(): Promise<{ release: GithubRelease; bundleUrl: string } | null> {
    const res = await fetch(`https://api.github.com/repos/${GITHUB_REPO}/releases?per_page=50`, {
      headers: {
        Accept: 'application/vnd.github+json',
        'User-Agent': 'immich-fork-updater',
      },
      signal: AbortSignal.timeout(12_000),
    });

    if (!res.ok) {
      throw new Error(`GitHub API respondió HTTP ${res.status}`);
    }

    const releases = (await res.json()) as GithubRelease[];
    const candidates: { release: GithubRelease; bundleUrl: string; publishedMs: number }[] = [];
    for (const release of releases) {
      if (release.draft) continue;
      const bundle = release.assets?.find((a) => a.name === 'immich-fork-deploy.tar.gz');
      if (bundle) {
        const publishedMs = release.published_at ? Date.parse(release.published_at) : 0;
        candidates.push({
          release,
          bundleUrl: bundle.browser_download_url,
          publishedMs: Number.isNaN(publishedMs) ? 0 : publishedMs,
        });
      }
    }
    candidates.sort((a, b) => b.publishedMs - a.publishedMs);
    if (candidates.length > 0) {
      return { release: candidates[0].release, bundleUrl: candidates[0].bundleUrl };
    }
    return null;
  }

  async getStatus(): Promise<ForkUpdateStatusDto> {
    const currentVersion = this.readCurrentVersion();
    const autoUpdateConfigured = this.isAutoUpdateConfigured();
    const lastLog = this.readLastLog();

    try {
      const latest = await this.fetchLatestBundleRelease();
      if (!latest) {
        return {
          repo: GITHUB_REPO,
          currentVersion,
          latestVersion: null,
          updateAvailable: false,
          releaseName: null,
          releaseNotes: null,
          releaseUrl: `https://github.com/${GITHUB_REPO}/releases`,
          publishedAt: null,
          downloadUrl: null,
          autoUpdateConfigured,
          lastLog,
        };
      }

      const latestVersion = latest.release.tag_name;
      return {
        repo: GITHUB_REPO,
        currentVersion,
        latestVersion,
        updateAvailable: latestVersion !== currentVersion,
        releaseName: latest.release.name || latestVersion,
        releaseNotes: latest.release.body || null,
        releaseUrl: latest.release.html_url,
        publishedAt: latest.release.published_at || null,
        downloadUrl: latest.bundleUrl,
        autoUpdateConfigured,
        lastLog,
      };
    } catch (e) {
      return {
        repo: GITHUB_REPO,
        currentVersion,
        latestVersion: null,
        updateAvailable: false,
        releaseName: null,
        releaseNotes: null,
        releaseUrl: `https://github.com/${GITHUB_REPO}/releases`,
        publishedAt: null,
        downloadUrl: null,
        autoUpdateConfigured,
        lastLog,
        error: e instanceof Error ? e.message : 'No se pudo consultar GitHub.',
      };
    }
  }

  async triggerUpdate(requestedTag?: string): Promise<{ started: boolean; targetVersion: string }> {
    if (!this.isAutoUpdateConfigured()) {
      throw new BadRequestException(
        'El servicio auto-updater aún no está activado en este CT. Ejecuta setup-auto-updater.sh una sola vez en el contenedor.',
      );
    }

    const latest = await this.fetchLatestBundleRelease();
    if (!latest) {
      throw new BadRequestException('No se encontró ningún paquete immich-fork-deploy.tar.gz en GitHub Releases.');
    }

    const targetVersion = requestedTag?.trim() || latest.release.tag_name;
    if (!/^[a-zA-Z0-9._-]+$/.test(targetVersion)) {
      throw new BadRequestException('Tag de versión inválido.');
    }

    const bundleUrl =
      targetVersion === latest.release.tag_name
        ? latest.bundleUrl
        : `https://github.com/${GITHUB_REPO}/releases/download/${targetVersion}/immich-fork-deploy.tar.gz`;

    try {
      writeFileSync(TARGET_FILE, `TARGET_TAG=${targetVersion}\nBUNDLE_URL=${bundleUrl}\n`, { mode: 0o644 });
      await execFileAsync('sudo', ['-n', '/bin/systemctl', 'start', '--no-block', 'immich-fork-updater.service'], {
        timeout: 10_000,
      });
      return { started: true, targetVersion };
    } catch (e) {
      throw new InternalServerErrorException(
        `No se pudo iniciar immich-fork-updater.service: ${e instanceof Error ? e.message : String(e)}`,
      );
    }
  }
}
