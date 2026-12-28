package com.samilososami.photorender;

/** A project action dialog is valid only for the current dialog, project and page. */
final class ProjectModalScope {
  static final class Token {
    private final String path;
    private final int page;
    private Token(String path, int page) { this.path=path; this.page=page; }
  }
  private Token current;

  Token begin(String path,int page) {
    return current = new Token(path,page);
  }
  boolean allows(Token token,String path,int page) {
    return token != null && token == current && token.path != null
        && token.path.equals(path) && token.page == page;
  }
  void end(Token token) { if (current == token) current=null; }
  void clear() { current=null; }
}
