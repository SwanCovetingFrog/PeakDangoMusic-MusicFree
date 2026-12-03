// 测试 QQ musicu 搜索
async function main() {
  const body = {
    comm: { ct: 24, cv: 0 },
    req_1: {
      method: 'DoSearchForQQMusicDesktop',
      module: 'music.search.SearchCgiService',
      param: {
        num_per_page: 20,
        page_num: 1,
        query: '海阔天空',
        search_type: 0,
      },
    },
  };
  const resp = await fetch('https://u.y.qq.com/cgi-bin/musicu.fcg', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json;charset=UTF-8',
      Referer: 'https://y.qq.com',
      'User-Agent':
        'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36',
      Cookie: 'uin=',
    },
    body: JSON.stringify(body),
  });
  const text = await resp.text();
  console.log('status', resp.status, 'len', text.length);
  console.log(text.slice(0, 800));
  try {
    const j = JSON.parse(text);
    const list = j?.req_1?.data?.body?.song?.list;
    console.log('req_1.code', j?.req_1?.code, 'list', Array.isArray(list) ? list.length : typeof list);
    console.log('is_filter', j?.req_1?.data?.meta?.is_filter, 'sum', j?.req_1?.data?.meta?.sum);
  } catch (e) {
    console.log('parse err', e.message);
  }
}
main().catch((e) => console.error(e));
