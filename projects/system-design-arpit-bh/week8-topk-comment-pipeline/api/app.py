from fastapi import FastAPI, Query

from topk.boards import top
from topk.bucket import UnsupportedOperationError


def create_app(store):
    app = FastAPI()

    @app.get("/top")
    def get_top(window: str = Query(...)):
        return top(store, window)

    return app
