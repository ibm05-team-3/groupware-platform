"""검색 가능한 권한 FAQ 중 벡터가 없는 청크를 채운다. 키와 벡터는 출력하지 않는다."""

import asyncio
import selectors

from app.config import get_settings
from app.db import Database
from app.knowledge.permission_faq.store import embed_missing_ready


async def main() -> None:
    database = Database(get_settings())
    try:
        async with database.sessions() as session:
            async with session.begin():
                count = await embed_missing_ready(session)
        print(f"EMBEDDED={count}")
    finally:
        await database.close()


if __name__ == "__main__":
    asyncio.run(main(), loop_factory=lambda: asyncio.SelectorEventLoop(selectors.SelectSelector()))
