// Gives the website the newest version and the number of downloads. GitHub counts every download of a release file,
// so there is no database. Vercel keeps the answer for five minutes and shows the old one while it asks again.

const repository = process.env.GITHUB_REPO || 'farabihasan727/bdm-app';

async function page(number) {
  const headers = { Accept: 'application/vnd.github+json', 'User-Agent': 'bdm-website' };
  // Optional. Without it GitHub answers 60 times an hour, which is enough because of the five minutes.
  if (process.env.GITHUB_TOKEN) headers.Authorization = `Bearer ${process.env.GITHUB_TOKEN}`;
  const answer = await fetch(`https://api.github.com/repos/${repository}/releases?per_page=100&page=${number}`, {
    headers,
    signal: AbortSignal.timeout(8000),
  });
  if (!answer.ok) throw new Error(`GitHub answered with ${answer.status}`);
  return answer.json();
}

module.exports = async (request, response) => {
  try {
    const releases = [];
    for (let number = 1; number <= 10; number++) {
      const list = await page(number);
      releases.push(...list);
      if (list.length < 100) break;
    }
    response.setHeader('Cache-Control', 'public, max-age=0, s-maxage=300, stale-while-revalidate=86400');
    response.status(200).json(
      releases
        .filter((release) => !release.draft && !release.prerelease)
        .map((release) => ({
          tag_name: release.tag_name,
          published_at: release.published_at,
          body: release.body,
          assets: release.assets.map((file) => ({
            name: file.name,
            size: file.size,
            digest: file.digest,
            download_count: file.download_count,
            browser_download_url: file.browser_download_url,
          })),
        })),
    );
  } catch (error) {
    // The page then asks GitHub itself.
    response.setHeader('Cache-Control', 'no-store');
    response.status(502).json({ error: String(error.message || error) });
  }
};
