async function main() {
  const url =
    'https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&p=1&n=5&w=' +
    encodeURIComponent('海阔天空') +
    '&cr=1&catZhida=1';
  const resp = await fetch(url, {
    headers: {
      Referer: 'https://y.qq.com/',
      'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36',
    },
  });
  const j = await resp.json();
  const list = j?.data?.song?.list;
  console.log('status', resp.status, 'total', j?.data?.song?.totalnum, 'list', Array.isArray(list) ? list.length : null);
  if (list && list[0]) console.log('first', list[0].songname, list[0].songmid, list[0].singer?.[0]?.name);
}
main().catch((e) => console.error(e));
