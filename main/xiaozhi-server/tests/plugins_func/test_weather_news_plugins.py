"""Tests for the newsnow plugin helpers.

The plugin talks to an external API, so the HTTP layer is replaced with a
fake client and every request is recorded. Nothing here touches the network.
"""
import httpx
import pytest

from plugins_func.functions import get_news_from_newsnow as news_module


class FakeResponse:
    def __init__(self, status_code=200, payload=None, text="", json_error=None):
        self.status_code = status_code
        self.payload = payload
        self.text = text
        self.json_error = json_error

    def json(self):
        if self.json_error is not None:
            raise self.json_error
        return self.payload


class FakeAsyncClient:
    """Stands in for httpx.AsyncClient and records what was requested."""

    requests = []
    responder = None
    init_kwargs = {}

    def __init__(self, *args, **kwargs):
        FakeAsyncClient.init_kwargs = kwargs

    async def __aenter__(self):
        return self

    async def __aexit__(self, *exc_info):
        return False

    async def get(self, url, params=None, headers=None):
        FakeAsyncClient.requests.append({"url": url, "params": params})
        return FakeAsyncClient.responder(url, params)


@pytest.fixture
def fake_http(monkeypatch):
    """Replace httpx.AsyncClient with the recording fake."""
    FakeAsyncClient.requests = []
    FakeAsyncClient.responder = lambda url, params: FakeResponse(payload={"code": "200"})
    FakeAsyncClient.init_kwargs = {}
    monkeypatch.setattr(httpx, "AsyncClient", FakeAsyncClient)
    return FakeAsyncClient


class FakeConn:
    def __init__(self, plugins=None):
        self.config = {"plugins": plugins or {}}
        self.client_ip = None


@pytest.mark.parametrize(
    "configured_url, expected_url, expected_params",
    [
        (None, "https://newsnow.busiyi.world/api/s", {"id": "thepaper"}),
        (
            "https://newsnow.busiyi.world/api/s?id=thepaper",
            "https://newsnow.busiyi.world/api/s",
            {"id": "thepaper"},
        ),
        (
            "https://newsnow.busiyi.world/api/s?id={source}",
            "https://newsnow.busiyi.world/api/s?id=thepaper",
            None,
        ),
        (
            "https://newsnow.busiyi.world/api/s",
            "https://newsnow.busiyi.world/api/s",
            {"id": "thepaper"},
        ),
        (
            "https://newsnow.busiyi.world/api/s?id=",
            "https://newsnow.busiyi.world/api/s",
            {"id": "thepaper"},
        ),
        (
            "https://newsnow.busiyi.world/api/s?id=thepaper&limit=5",
            "https://newsnow.busiyi.world/api/s",
            {"id": "thepaper", "limit": "5"},
        ),
    ],
)
def test_news_api_url_forms(configured_url, expected_url, expected_params):
    url, params = news_module._build_news_api_url("thepaper", configured_url)

    assert url == expected_url
    assert params == expected_params


async def test_news_api_url_forms_are_actually_requested(fake_http):
    """配置里写了 id 也不能拼出脏串。"""
    fake_http.responder = lambda url, params: FakeResponse(
        payload={"items": [{"id": "1", "title": "标题"}]}
    )
    conn = FakeConn({"get_news_from_newsnow": {"url": "https://newsnow.busiyi.world/api/s?id=thepaper"}})

    await news_module.fetch_news_from_api(conn, "thepaper")

    assert fake_http.requests[0]["url"] == "https://newsnow.busiyi.world/api/s"
    assert fake_http.requests[0]["params"] == {"id": "thepaper"}


async def test_news_items_must_be_a_list(fake_http):
    fake_http.responder = lambda url, params: FakeResponse(payload={"items": "oops"})

    assert await news_module.fetch_news_from_api(FakeConn(), "thepaper") == []


async def test_news_items_without_title_are_filtered_out(fake_http):
    fake_http.responder = lambda url, params: FakeResponse(
        payload={"items": [{"id": "1"}, {"id": "2", "title": ""}]}
    )

    assert await news_module.fetch_news_from_api(FakeConn(), "thepaper") == []


async def test_news_items_keep_valid_entries(fake_http):
    fake_http.responder = lambda url, params: FakeResponse(
        payload={"items": [{"id": "1", "title": ""}, {"id": "2", "title": "有效标题"}]}
    )

    items = await news_module.fetch_news_from_api(FakeConn(), "thepaper")

    assert items == [{"id": "2", "title": "有效标题"}]
