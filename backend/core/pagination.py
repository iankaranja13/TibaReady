from rest_framework.pagination import PageNumberPagination


class StandardPagination(PageNumberPagination):
    """25 per page by default; clients (e.g. the county dashboard) may ask for up to 500 via ?page_size=."""

    page_size = 25
    page_size_query_param = "page_size"
    max_page_size = 500
