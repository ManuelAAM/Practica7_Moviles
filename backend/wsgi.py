"""WSGI entrypoint for Flask / Gunicorn."""

from dotenv import load_dotenv

load_dotenv()

from app.server import create_app  # noqa: E402

app = create_app()

if __name__ == "__main__":
    import os

    app.run(
        host=os.getenv("HOST", "0.0.0.0"),
        port=int(os.getenv("PORT", "5000")),
        debug=os.getenv("FLASK_DEBUG", "0") == "1",
    )
